from contextlib import ExitStack
import unittest
from unittest.mock import patch

from fastapi import FastAPI
import httpx
from sqlalchemy import select, update
from sqlalchemy.ext.asyncio import async_sessionmaker, create_async_engine

from app.api.v1.mail_auth import EmailChallenge
from app.api.v1.router import api_router
from app.config import get_settings
from app.database import Base, get_db_session
from app.models import User
from app.security import create_access_token, hash_password


class MailAuthTests(unittest.IsolatedAsyncioTestCase):
    async def asyncSetUp(self):
        self.stack = ExitStack()
        self.addCleanup(self.stack.close)
        self.stack.enter_context(patch.object(get_settings(), "smtp_host", "smtp.example.com"))
        self.stack.enter_context(patch.object(get_settings(), "smtp_from", "service@example.com"))
        self.sent = self.stack.enter_context(patch("app.api.v1.mail_auth.send_email"))
        self.engine = create_async_engine("sqlite+aiosqlite:///:memory:")
        self.sessions = async_sessionmaker(self.engine, expire_on_commit=False)
        async with self.engine.begin() as connection:
            await connection.run_sync(Base.metadata.create_all)
        self.email = "owner@example.com"
        async with self.sessions() as session:
            password = hash_password("old password")
            self.user = User(email=self.email, hashed_password=password)
            self.admin = User(email="admin@example.com", hashed_password=password, role="admin")
            session.add_all([self.user, self.admin])
            await session.commit()

        async def db():
            async with self.sessions() as session:
                yield session

        api = FastAPI()
        api.include_router(api_router)
        api.dependency_overrides[get_db_session] = db
        self.client = httpx.AsyncClient(transport=httpx.ASGITransport(app=api), base_url="http://test/api/v1/")

    async def asyncTearDown(self):
        await self.client.aclose()
        await self.engine.dispose()

    @staticmethod
    def headers(user):
        return {"Authorization": "Bearer "+create_access_token(str(user.id))}

    async def post(self, path, **params):
        return await self.client.post("auth/"+path, json=params, headers=self.headers(self.user))

    def code(self):
        return self.sent.call_args.args[-1]

    async def verified(self):
        r = await self.client.get("auth/email/status", headers=self.headers(self.user))
        return r.json()["verified"]

    async def verify(self):
        self.assertEqual((await self.post("email/request")).status_code, 202)
        code = self.code()
        self.assertRegex(code, r"^[0-9]{8}$")
        async with self.sessions() as session:
            challenge = await session.scalar(select(EmailChallenge))
            self.assertNotEqual(challenge.digest, code)
        self.assertEqual((await self.post("email/verify", code=code)).status_code, 200)
        self.assertTrue(await self.verified())
        self.assertEqual((await self.post("email/verify", code=code)).status_code, 400)

    async def test_opaque_reset_and_session_invalidation(self):
        response = await self.post("password/request", email="nobody@example.com")
        self.assertEqual(response.status_code, 202)
        self.sent.assert_not_called()
        await self.verify()
        present = await self.client.post("auth/password/request", json={"email": self.email})
        self.assertEqual(present.json(), response.json())
        self.assertEqual(self.sent.call_args.args[:2], (self.email, "reset"))
        code = self.code()
        self.assertNotIn(code, present.text)
        self.assertEqual((await self.post("password/request", email=self.email)).json(), response.json())
        self.assertEqual(self.sent.call_count, 2)
        self.assertEqual((await self.post("email/verify", code=code)).status_code, 400)
        body = {"email": self.email, "code": code, "password": "changed password"}
        self.assertEqual((await self.client.post("auth/password/reset", json=body)).status_code, 200)
        self.assertEqual((await self.client.post("auth/password/reset", json=body)).status_code, 400)
        me = await self.client.get("auth/me", headers=self.headers(self.user))
        self.assertEqual(me.status_code, 401)
        for pwd, status in [("old password", 401), ("changed password", 200)]:
            login = await self.client.post("auth/login", data={"username": self.email, "password": pwd})
            self.assertEqual(login.status_code, status)

    async def test_attempt_cap_and_delivery_config(self):
        await self.post("email/request")
        valid = self.code()
        self.assertEqual((await self.post("email/request")).status_code, 429)
        wrong = "10000000" if valid != "10000000" else "20000000"
        for _ in range(5):
            self.assertEqual((await self.post("email/verify", code=wrong)).status_code, 400)
        self.assertEqual((await self.post("email/verify", code=valid)).status_code, 400)
        self.assertFalse(await self.verified())
        with patch.object(get_settings(), "smtp_host", None):
            self.assertEqual((await self.post("password/request", email=self.email)).status_code, 503)

    async def test_expiry_and_admin_email_edit(self):
        await self.verify()
        await self.post("password/request", email=self.email)
        async with self.sessions() as session:
            await session.execute(update(EmailChallenge).values(expires_at=1))
            await session.commit()
        result = await self.post("password/reset", email=self.email, code=self.code(), password="new password")
        self.assertEqual(result.status_code, 400)
        edit = await self.client.patch("users/"+str(self.user.id), headers=self.headers(self.admin),
                                       json={"email": "admin-edited@example.com"})
        self.assertEqual(edit.status_code, 200)
        async with self.sessions() as session:
            from app.api.v1.mail_auth import EmailVerification
            self.assertIsNone(await session.get(EmailVerification, self.user.id))

    async def test_email_edit_proves_new_mailbox(self):
        new = {"current_password":"old password", "email":"new@example.com"}
        async def edit(**extra):
            return await self.client.patch("users/me", json={**new, **extra}, headers=self.headers(self.user))
        self.assertEqual((await edit()).status_code, 428)
        self.assertEqual((await self.post("email/request", **new)).status_code, 202)
        self.assertEqual(self.sent.call_args.args[:2], (new["email"], "change"))
        self.assertEqual((await self.post("email/verify", code=self.code())).status_code, 400)
        self.assertEqual((await edit(email="wrong@example.com", email_code=self.code())).status_code, 400)
        self.assertEqual((await edit(email_code=self.code())).status_code, 200)
        async with self.sessions() as session:
            from app.api.v1.mail_auth import is_verified
            user = await session.get(User, self.user.id)
            self.assertEqual(user.email, new["email"])
            self.assertTrue(await is_verified(session, user))
