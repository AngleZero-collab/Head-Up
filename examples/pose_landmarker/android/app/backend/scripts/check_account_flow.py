"""Smoke-test the real HTTP stack and SQLite startup without touching user data."""

import os
from pathlib import Path
import secrets
import socket
import subprocess
import sys
import tempfile
import time
from contextlib import contextmanager
from datetime import date

import httpx


@contextmanager
def running_api(env):
    with socket.socket() as sock:
        sock.bind(("127.0.0.1", 0))
        port = sock.getsockname()[1]
    command = [sys.executable, "-m", "uvicorn", "app.main:app", "--host", "127.0.0.1",
               "--port", str(port), "--no-access-log", "--log-level", "warning"]
    proc = subprocess.Popen(command, cwd=Path(__file__).resolve().parents[1], env=env)
    try:
        with httpx.Client(base_url=f"http://127.0.0.1:{port}", trust_env=False, timeout=10) as client:
            for _ in range(100):
                if proc.poll() is not None:
                    raise RuntimeError("Local test API exited during startup")
                try:
                    client.get("/health").raise_for_status()
                    break
                except httpx.ConnectError:
                    time.sleep(0.15)
            else:
                raise TimeoutError("Local API did not become ready")
            yield client
    finally:
        proc.terminate()
        proc.wait(timeout=10)


def login(client, email, password):
    response = client.post("/api/v1/auth/login", data={"username": email, "password": password})
    return {"Authorization": "Bearer " + response.raise_for_status().json()["access_token"]}


def main():
    with tempfile.TemporaryDirectory() as directory:
        db = (Path(directory) / "integration.db").as_posix()
        env = dict(os.environ, DATABASE_URL=f"sqlite+aiosqlite:///{db}", SECRET_KEY=secrets.token_urlsafe(48),
                   ADMIN_EMAIL="", ADMIN_PASSWORD="")
        credentials = {"email": "owner@example.com", "password": secrets.token_urlsafe(14)}
        member = {"email": "member@example.com", "password": secrets.token_urlsafe(14)}
        new_password = secrets.token_urlsafe(16)
        with running_api(env) as client:
            client.post("/api/v1/auth/register", json={**credentials, "subscription_tier": "family"}).raise_for_status()
            owner = login(client, **credentials)
            invalid = client.patch("/api/v1/users/me", headers=owner, json={"password": new_password})
            assert invalid.status_code == 422 and new_password not in invalid.text
            invitation = client.get("/api/v1/family/me", headers=owner).raise_for_status().json()["family"]["invite_code"]
            assert client.post("/api/v1/family/join", headers=owner, json={"invite_code": invitation}).status_code == 409
            client.post("/api/v1/auth/register", json=member).raise_for_status()
            other = login(client, **member)
            client.post("/api/v1/family/join", headers=other, json={"invite_code": invitation}).raise_for_status()
            assert client.post("/api/v1/family/leave", headers=owner).status_code == 409
            assert client.get("/api/v1/reports/family", headers=other).status_code == 403
            report = {"record_date": date.today().isoformat(), "slouch_count": 2, "ai_intercept_rate": 0.5,
                      "batch_id": "1aaf626f-8943-4a63-8cfa-6ed253509dda"}
            client.post("/api/v1/reports/sync", headers=owner, json=[report]).raise_for_status()
            client.patch("/api/v1/users/me", headers=owner, json={
                "display_name": "Owner", "current_password": credentials["password"], "password": new_password,
            }).raise_for_status()

        with running_api(env) as client:
            assert client.get("/api/v1/users/me", headers=owner).status_code == 401
            signed_in = login(client, credentials["email"], new_password)
            assert client.get("/api/v1/users/me", headers=signed_in).json()["display_name"] == "Owner"
            assert client.get("/api/v1/family/dashboard", headers=signed_in).json()["member_count"] == 2
            assert len(client.get("/api/v1/reports/me", headers=signed_in).json()) == 1
            assert client.get("/api/v1/reports/me", headers=other).json() == []
            assert client.post("/api/v1/reports/sync", headers=signed_in, json=[report]).json()["inserted"] == 0
            client.get("/api/v1/family/leaderboard", headers=signed_in).raise_for_status()
            client.post("/api/v1/family/leave", headers=other).raise_for_status()
            assert client.get("/api/v1/family/dashboard", headers=signed_in).json()["member_count"] == 1
        print("PASS: local HTTP, SQLite restart, account edits, session revocation, family access and report isolation")


if __name__ == "__main__":
    main()
