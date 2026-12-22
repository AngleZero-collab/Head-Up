import unittest
from datetime import date, datetime, timezone
from uuid import uuid4

import httpx
from fastapi import FastAPI
from sqlalchemy.ext.asyncio import async_sessionmaker, create_async_engine

from app.api.v1.router import api_router
from app.database import Base, get_db_session
from app.models import DailyReport, Family, PostureAggregate, User
from app.security import create_access_token


class AnalyticsTests(unittest.IsolatedAsyncioTestCase):
    async def asyncSetUp(self):
        self.engine = create_async_engine("sqlite+aiosqlite:///:memory:")
        self.sessions = async_sessionmaker(self.engine, expire_on_commit=False)
        async with self.engine.begin() as connection:
            await connection.run_sync(Base.metadata.create_all)

        async def db():
            async with self.sessions() as session:
                yield session

        api = FastAPI()
        api.include_router(api_router)
        api.dependency_overrides[get_db_session] = db
        self.client = httpx.AsyncClient(transport=httpx.ASGITransport(app=api), base_url="http://test/api/v1/")
        async with self.sessions() as session:
            family = Family(name="A", invite_code="TESTCODE")
            session.add(family)
            await session.flush()
            self.users = {}
            for name in ("admin", "family_manager", "child", "outsider", "guest"):
                user = User(email=name+"@example.com", hashed_password="never-shown",
                            role=name if name in ("admin", "family_manager", "guest") else "user")
                if name in ("child", "family_manager"):
                    user.family_id = family.id
                    user.subscription_tier = "family"
                session.add(user)
                self.users[name] = user
            await session.commit()
        self.day = date(2026, 12, 13)
        self.params = dict(start=self.day.isoformat(), end=self.day.isoformat())
        self.sample = dict(sample_id=str(uuid4()), duration_ms=1500, offset_minutes=480,
                           timestamp_ms=int(datetime(2026,12,12,16,0,tzinfo=timezone.utc).timestamp()*1000),
                           zone="WARNING", angle=14, raw_angle=14.2, neck_flexion=3,
                           shoulder_balance=2, confidence=.92, rapid_fall=False, source="foreground")

    async def asyncTearDown(self):
        await self.client.aclose()
        await self.engine.dispose()

    def auth(self, name):
        token = create_access_token(str(self.users[name].id))
        return {"Authorization": "Bearer " + token}

    async def share(self, user="child", **overrides):
        payload = dict(confirmed=True, samples=[self.sample])
        payload.update(overrides)
        return await self.client.post("analytics/samples", headers=self.auth(user), json=payload)

    async def get(self, user="admin", **params):
        path = "records" if "kind" in params else "summary"
        return await self.client.get("analytics/"+path, headers=self.auth(user), params={**self.params, **params})

    async def test_scope_and_no_credentials(self):
        self.assertEqual((await self.client.get("analytics/summary", params=self.params)).status_code, 401)
        self.assertEqual((await self.get("child")).status_code, 403)
        self.assertEqual((await self.get("guest", kind="sample")).status_code, 403)
        self.assertEqual((await self.get("family_manager", kind="sample")).status_code, 403)
        other = str(self.users["outsider"].id)
        self.assertEqual((await self.get("family_manager", kind="report", member=other)).status_code, 404)
        self.assertEqual((await self.get(start="2026-12-14")).status_code, 422)
        await self.share()
        family = (await self.get("family_manager")).json()
        self.assertEqual(len(family["members"]), 2)
        self.assertEqual(family["days"], [])
        self.assertNotIn(other, str(family))
        r = await self.get()
        self.assertEqual(len(r.json()["members"]), 5)
        self.assertIn("no-store", r.headers["cache-control"])
        self.assertNotIn("never-shown", r.text)

    async def test_sharing_retry_dates_filters_and_owner_removal(self):
        self.assertEqual((await self.share("guest")).status_code, 403)
        self.assertEqual((await self.share(confirmed=False)).status_code, 422)
        self.assertEqual((await self.share(samples=[dict(self.sample, user_id=str(uuid4()))])).status_code, 422)
        for user, count in [("child", 1), ("child", 0), ("outsider", 1)]:
            self.assertEqual((await self.share(user)).json(), {"inserted": count})
        d = (await self.get()).json()["days"]
        self.assertEqual([row["warning"] for row in d], [1500, 1500])
        midnight = (await self.get(kind="sample", hour=0)).json()
        self.assertEqual(midnight["hourly"], [3000] + [0]*23)
        self.assertEqual(midnight["total"], 2)
        self.assertEqual((await self.get(kind="sample", hour=1)).json()["total"], 0)
        self.assertEqual((await self.get(kind="report", hour=0)).status_code, 422)
        self.assertEqual((await self.get(kind="sample", zone="SAFE")).json()["total"], 0)
        self.assertEqual((await self.get(kind="sample", start="2026-12-12", end="2026-12-12")).json()["total"], 0)
        r = await self.client.delete("analytics/samples", headers=self.auth("child"))
        self.assertEqual(r.json(), {"deleted": 1})
        rows = (await self.get(kind="sample")).json()["rows"]
        self.assertEqual([r["user_id"] for r in rows], [str(self.users["outsider"].id)])

    async def test_multiple_modes_and_report_batches_are_not_double_counted(self):
        owner = self.users["child"].id
        await self.share()
        async with self.sessions() as session:
            for mode in ("OBSERVATION", "GUARDING"):
                session.add(PostureAggregate(user_id=owner, record_date=self.day, mode=mode,
                    green_seconds=60, yellow_seconds=10, red_seconds=2, unknown_seconds=1,
                    client_aggregate_id=mode, idempotency_key=mode, scoring_version=1,
                    raw_points=3, challenge_points=2))
            for count in (2,4):
                session.add(DailyReport(user_id=owner, record_date=self.day, slouch_count=count, ai_intercept_rate=.4))
            session.add(DailyReport(user_id=self.users["outsider"].id, record_date=self.day,
                                    slouch_count=0, ai_intercept_rate=0))
            await session.commit()
        rows = (await self.get()).json()["days"]
        day = next(d for d in rows if d["user_id"] == str(owner))
        self.assertAlmostEqual(day["intercept_sum"], .8)
        self.assertEqual([day[k] for k in ("safe","warning","danger","unknown","slouches","samples")],
                         [120000, 20000, 4000, 2000, 6, 1])
        self.assertIsNone(next(d["source"] for d in rows if d["user_id"] != str(owner)))
        for kind in ("report", "aggregate"):
            self.assertEqual((await self.get("family_manager", kind=kind)).json()["total"], 2)

    async def test_beyond_1000_with_identical_timestamps(self):
        for size in (500,500,1):
            r = await self.share(samples=[dict(self.sample, sample_id=str(uuid4())) for _ in range(size)])
            self.assertEqual(r.json(), {"inserted": size})
        pages = [(await self.get(kind="sample", limit=500, offset=n)).json() for n in (0,500,1000)]
        self.assertEqual(pages[-1]["total"], 1001)
        self.assertEqual(len({r["sample_id"] for page in pages for r in page["rows"]}), 1001)
