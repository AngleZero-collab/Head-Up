"""Local only. No network route can grant first-admin privileges."""
import asyncio
import os
from getpass import getpass
from pathlib import Path
import subprocess
import sys
import time
from urllib.error import URLError
from urllib.request import urlopen
import webbrowser

from pydantic import ValidationError
from sqlalchemy import select

os.chdir(Path(__file__).resolve().parent)
if __name__ == "__main__" and not Path(".env").is_file():
    raise SystemExit("請先執行 start_dev_backend.ps1 初始化本機服務。")
from app.database import AsyncSessionLocal, Base, engine
from app.main import ensure_user_account_columns
from app.models import User
from app.schemas import UserCreate
from app.security import hash_password


async def prepare():
    async with engine.begin() as connection:
        await connection.run_sync(Base.metadata.create_all)
        await connection.run_sync(ensure_user_account_columns)
    async with AsyncSessionLocal() as session:
        if await session.scalar(select(User.id).where(User.role == "admin").limit(1)):
            return
        print("首次使用，請為這個後端建立獨立的系統管理員帳號。")
        while True:
            email = input("管理員信箱（不可與既有成員重複） ").strip().lower()
            if await session.scalar(select(User.id).where(User.email == email)):
                print("此信箱已使用，請選擇其他信箱。")
                continue
            password = getpass("設定密碼（12–128 個字元，輸入時不顯示） ")
            if len(password) < 12 or password != getpass("請再輸入相同的密碼 "):
                print("請確認密碼長度及兩次輸入是否一致。")
                continue
            try:
                account = UserCreate(email=email, password=password)
            except ValidationError:
                print("請確認信箱格式及密碼長度。")
                continue
            session.add(User(email=account.email.lower(), display_name="Head Up 管理員",
                             hashed_password=hash_password(password), role="admin", subscription_tier="admin"))
            await session.commit()
            return


def online():
    try:
        with urlopen("http://127.0.0.1:8000/dashboard", timeout=2) as response:
            if b"/dashboard/dashboard.js" not in response.read():
                raise SystemExit("連接埠 8000 已有其他服務，請關閉舊版服務後再試。")
            return True
    except URLError:
        return False


if __name__ == "__main__":
    asyncio.run(prepare())
    if not online():
        server = subprocess.Popen([sys.executable, "run_local.py"], creationflags=subprocess.CREATE_NO_WINDOW)
        for _ in range(40):
            time.sleep(.4)
            if server.poll() is not None:
                raise SystemExit("後端未啟動，請檢查連接埠或設定。")
            if online():
                break
        else:
            raise SystemExit("啟動逾時，請檢查後端。")
    webbrowser.open("http://127.0.0.1:8000/dashboard")
