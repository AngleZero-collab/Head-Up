"""Run a private, persistent development API on this computer only."""

import os
from pathlib import Path
import secrets

import uvicorn


def main():
    root = Path(__file__).resolve().parent
    os.chdir(root)
    env_file = root / ".env"
    if not env_file.exists():
        # Create the secret once. Never overwrite the user's existing configuration.
        with env_file.open("x", encoding="utf-8") as stream:
            stream.write("DATABASE_URL=sqlite+aiosqlite:///./headup-local.db\n")
            stream.write("SECRET_KEY=" + secrets.token_urlsafe(48) + "\n")
    uvicorn.run("app.main:app", host="127.0.0.1", port=8000, access_log=False)


if __name__ == "__main__":
    main()
