import asyncio
import gzip
import hashlib
import time
import unittest
from datetime import datetime, timezone
from unittest.mock import patch

import httpx
from fastapi import FastAPI
from sqlalchemy import select, update
from sqlalchemy.ext.asyncio import async_sessionmaker, create_async_engine

from app.api.v1.backups import BackupChunk
from app.api.v1.live import Presence
from app.api.v1.mail_auth import mark_verified
from app.api.v1.router import api_router
from app.config import get_settings
from app.database import Base, get_db_session
from app.models import Family, User
from app.security import create_access_token, hash_password


class CloudTests(unittest.IsolatedAsyncioTestCase):
    async def asyncSetUp(self):
        engine = create_async_engine("sqlite+aiosqlite:///:memory:")
        self.addAsyncCleanup(engine.dispose)
        self.db = async_sessionmaker(engine, expire_on_commit=False)
        async with engine.begin() as c:
            await c.run_sync(Base.metadata.create_all)

        async def session():
            async with self.db() as db:
                yield db

        app = FastAPI()
        app.include_router(api_router)
        app.dependency_overrides[get_db_session] = session
        self.client = httpx.AsyncClient(transport=httpx.ASGITransport(app=app), base_url="https://local/api/v1/")
        self.addAsyncCleanup(self.client.aclose)
        self.people = {}
        async with self.db() as db:
            family = Family(name="Test", invite_code="testing")
            db.add(family)
            await db.flush()
            for role in ("user", "guest", "family_manager", "admin", "outsider"):
                user = User(role=role if role != "outsider" else "user", email=role+"@example.com",
                            hashed_password="unused", family_id=family.id if role in ("user","family_manager") else None,
                            subscription_tier="family" if role == "family_manager" else "individual")
                self.people[role] = user
                db.add(user)
            await db.commit()

    def headers(self, who="user"):
        return {"Authorization": "Bearer " + create_access_token(str(self.people[who].id))}

    async def test_presence_consent_scope_ttl_and_withdrawal(self):
        async def view(who="admin"):
            return await self.client.get("live",headers=self.headers(who))

        self.assertEqual((await view("user")).status_code,403)
        self.assertEqual((await view()).json(),{})
        async def enable(who):
            return (await self.client.put("live/sharing",headers=self.headers(who),json={"confirmed":True})).json()["publisher"]
        publisher = await enable("user")
        await enable("outsider")
        pulse = dict(publisher=publisher,day=datetime.now(timezone.utc).date().isoformat(),offset=0,
                     seconds=30,monitoring=True,safe=22000,warning=5000,danger=3000,unknown=0,
                     reading={"zone":"SAFE","angle":4,"neck":2,"shoulder":1,"distance":32})
        async def send(who="user", **kw):
            return (await self.client.post("live/pulse",headers=self.headers(who),json={**pulse,**kw})).status_code
        self.assertEqual(await send("outsider"),409)
        self.assertEqual(await send(monitoring=False),422)
        self.assertEqual(await send(safe=86400000),422)
        self.assertEqual(await send(),204)
        uid = str(self.people["user"].id)
        family = (await view("family_manager")).json()
        self.assertEqual(list(family),[uid])
        self.assertEqual(family[uid]["reading"]["angle"],4)
        self.assertNotIn(publisher,str(family))
        self.assertEqual(family[uid]["status"],"monitoring")
        async with self.db() as db:
            await db.execute(update(Presence).values(seen=int(time.time())-31))
            await db.commit()
        expired = (await view()).json()[uid]
        self.assertEqual(expired["status"],"offline")
        self.assertNotIn("reading",expired)
        self.assertEqual(await send(monitoring=False,seconds=0,reading=None),204)
        self.assertEqual((await view()).json()[uid]["status"],"online")
        await enable("user")
        self.assertEqual(await send(),409)
        await self.client.delete("live/sharing",headers=self.headers())
        self.assertNotIn(uid,(await view()).json())

    async def test_encrypted_backup_restore_conflicts_and_deletion(self):
        data = gzip.compress(b'[{"dragon_level":8,"course_history_v1":["item"]}]')
        digest = hashlib.sha256(data).hexdigest()
        uri = "backups/chunks/"+digest
        header = self.headers()
        self.assertEqual((await self.client.get("backups",headers=self.headers("guest"))).status_code,403)
        self.assertEqual((await self.client.put(uri,headers=header,content=b"bad")).status_code,422)
        for _ in range(2):
            self.assertEqual((await self.client.put(uri,headers=header,content=data)).status_code,200)
        async with self.db() as db:
            sealed = await db.scalar(select(BackupChunk.sealed))
            self.assertNotIn(data,sealed)
        manifest = dict(version=1,parts=[dict(kind="progress",digest=digest,rows=1)])
        async def publish(**kw):
            return await self.client.post("backups",headers=header,json={**manifest,**kw})
        first = (await publish()).json()["revision"]
        self.assertEqual((await publish()).status_code,409)
        self.assertEqual((await publish(revision=first,parts=[dict(kind="progress",digest="a"*64,rows=1)])).status_code,422)
        self.assertEqual((await self.client.get("backups",headers=header)).json()["revision"],first)
        self.assertEqual((await self.client.get(uri,headers=header)).content,data)
        for who in ("outsider","admin","family_manager"):
            self.assertEqual((await self.client.get(uri,headers=self.headers(who))).status_code,404)
        second = (await publish(revision=first)).json()["revision"]
        self.assertEqual((await publish(revision=first)).status_code,409)
        for rev,code in [(first,409),(second,200)]:
            res = await self.client.delete("backups",headers=header,params={"revision":rev})
            self.assertEqual(res.status_code,code)
        self.assertEqual((await self.client.get(uri,headers=header)).status_code,404)

    async def test_verify_before_access(self):
        with patch.object(get_settings(),"cloud_mode",True):
            for who,path in [("user","backups"),("admin","live")]:
                self.assertEqual((await self.client.get(path,headers=self.headers(who))).status_code,403)
                async with self.db() as db:
                    user=self.people[who]
                    await mark_verified(db,user.id,user.email)
                    await db.commit()
                self.assertEqual((await self.client.get(path,headers=self.headers(who))).status_code,200)

    async def test_renewal_rotates_expires_and_checks_version(self):
        user=self.people["user"]
        async with self.db() as db:
            await db.execute(update(User).where(User.id==user.id).values(hashed_password=hash_password("test password")))
            await db.commit()
        async def login():
            response=await self.client.post("auth/login",data={"username":user.email,"password":"test password"},
                                            headers={"X-HeadUp-Mobile":"1"})
            return {"refresh_token":response.json()["refresh_token"]}
        async def renew(grant):
            return await self.client.post("auth/refresh",json=grant)
        first=await login()
        second=(await renew(first)).json()
        self.assertNotEqual(first["refresh_token"],second["refresh_token"])
        self.assertEqual((await renew(first)).status_code,401)
        token={"refresh_token":second["refresh_token"]}
        self.assertEqual((await self.client.post("auth/logout",json=token)).status_code,204)
        self.assertEqual((await renew(token)).status_code,401)
        more=await login()
        async with self.db() as db:
            await db.execute(update(User).where(User.id==user.id).values(session_version=1))
            await db.commit()
        self.assertEqual((await renew(more)).status_code,401)
