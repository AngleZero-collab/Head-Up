import unittest
from unittest.mock import patch

import httpx
from fastapi import FastAPI
from sqlalchemy import select
from sqlalchemy.ext.asyncio import async_sessionmaker, create_async_engine

from app.api.v1.router import api_router
from app.database import Base, get_db_session
from app.main import ensure_user_account_columns, seed_admin_account
from app.models import User


class AccountTests(unittest.IsolatedAsyncioTestCase):
    async def asyncSetUp(self):
        self.engine = create_async_engine("sqlite+aiosqlite:///:memory:")
        self.sessions = async_sessionmaker(self.engine, expire_on_commit=False)
        async with self.engine.begin() as conn:
            await conn.run_sync(Base.metadata.create_all)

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

    async def login(self, email, password="first password"):
        return await self.client.post("auth/login", data={"username": email, "password": password})

    async def register(self, email):
        result = await self.client.post("auth/register", json={"email": email, "password": "first password"})
        self.assertEqual(result.status_code, 201)
        token = (await self.login(email)).json()["access_token"]
        return {"Authorization": f"Bearer {token}"}

    async def test_account_changes_revoke_only_the_correct_sessions(self):
        a = await self.register("A@example.com")
        b = await self.register("b@example.com")
        edit = lambda **data: self.client.patch("users/me", headers=a, json=data)
        self.assertEqual((await edit(role="admin")).status_code, 422)
        self.assertEqual((await edit(display_name="  ")).status_code, 422)
        self.assertEqual((await edit(display_name="  Lin  ")).json()["display_name"], "Lin")
        self.assertEqual((await edit(password="new password")).status_code, 422)
        self.assertEqual((await edit(password="new password", current_password="wrong")).status_code, 403)
        conflict = await edit(email="B@example.com", display_name="lost", current_password="first password")
        self.assertEqual(conflict.status_code, 409)
        self.assertEqual((await self.client.get("users/me", headers=a)).json()["display_name"], "Lin")
        changed = await edit(email="C@example.com", password="new password", current_password="first password")
        self.assertEqual(changed.status_code, 200)
        self.assertEqual(changed.json()["email"], "c@example.com")
        self.assertEqual((await self.client.get("users/me", headers=a)).status_code, 401)
        self.assertEqual((await self.client.get("users/me", headers=b)).status_code, 200)
        self.assertEqual((await self.login("a@example.com")).status_code, 401)
        self.assertEqual((await self.login("c@example.com")).status_code, 401)
        self.assertEqual((await self.login("c@example.com", "new password")).status_code, 200)

    async def test_sync_retry_and_account_isolation(self):
        a = await self.register("one@example.com")
        b = await self.register("two@example.com")
        report = {"record_date": "2026-12-10", "slouch_count": 3, "ai_intercept_rate": 0.5,
                  "batch_id": "01987654-3210-4444-8888-abcdef123456"}
        for headers, expected in [(a, 1), (a, 0), (b, 1)]:
            response = await self.client.post("reports/sync", headers=headers, json=[report])
            self.assertEqual(response.json(), {"inserted": expected})
        report["batch_id"] = "01987654-3210-4444-8888-abcdef123457"
        await self.client.post("reports/sync", headers=a, json=[report])
        for headers, n in [(a, 2), (b, 1)]:
            records = (await self.client.get("reports/me", headers=headers)).json()
            profile = (await self.client.get("users/me", headers=headers)).json()
            self.assertEqual(len(records), n)
            self.assertTrue(all(record["user_id"] == profile["id"] for record in records))

    async def test_guest_cannot_edit_credentials_or_view_users(self):
        guest = await self.client.post("auth/guest", json={"device_id": "device-for-tests"})
        headers = {"Authorization": "Bearer " + guest.json()["access_token"]}
        self.assertEqual((await self.client.patch("users/me", headers=headers, json={"display_name": "X"})).status_code, 403)
        self.assertEqual((await self.client.get("users", headers=headers)).status_code, 403)

    async def test_admin_bootstrap_does_not_promote_existing_user(self):
        headers = await self.register("existing@example.com")
        with patch("app.main.settings") as config:
            config.admin_email = "existing@example.com"
            config.admin_password = "test-only-passphrase"
            config.admin_subscription_tier = "admin"
            async with self.engine.begin() as conn:
                await seed_admin_account(conn)
        self.assertEqual((await self.client.get("users", headers=headers)).status_code, 403)

    async def test_upgrade_preserves_existing_accounts_and_can_run_twice(self):
        async with self.engine.begin() as conn:
            await conn.exec_driver_sql("ALTER TABLE users DROP COLUMN session_version")
            await conn.exec_driver_sql(
                "INSERT INTO users (id,email,hashed_password,role,subscription_tier) "
                "VALUES ('1234567890abcdef1234567890abcdef','old@example.com','unchanged','user','individual')"
            )
            await conn.run_sync(ensure_user_account_columns)
            await conn.run_sync(ensure_user_account_columns)
        async with self.sessions() as session:
            old = await session.scalar(select(User))
            self.assertEqual((old.email, old.hashed_password, old.session_version), ("old@example.com", "unchanged", 0))
