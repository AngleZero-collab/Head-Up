# Heads Up FastAPI Backend

Head Up 帳號、姿勢報表、即時成員管理與個人雲端存檔。正式主機請依 [部署與還原指南](DEPLOYMENT.md) 操作。下方本機設定只供開發。

## Run Locally

```powershell
python -m venv .venv
.venv\Scripts\Activate.ps1
pip install -r requirements.txt
copy .env.example .env
uvicorn app.main:app --reload
```

For Android testing on Windows with Python 3.11, the helper prepares an isolated environment, generates a private signing key if there is no existing `.env`, and starts the API on this computer only. Keep `.env` and `headup-local.db` private and retain both between runs.

```powershell
.\start_dev_backend.ps1
```

The default local `.env.example` uses SQLite so login/register can work before PostgreSQL is installed. The Android debug build calls `http://10.0.2.2:8000/`, which maps the emulator to this backend running on your Windows machine.

For a physical phone, set the HTTPS API base URL in `examples/pose_landmarker/android/app/local.properties` and rebuild the APK. The Android network security policy blocks plain HTTP on LAN addresses.

```properties
headupApiBaseUrl=https://YOUR_API_DOMAIN/
```

For a USB-only session, keep the backend running. Connect one authorized Android phone and run `.\connect_android_usb.ps1` from this folder. Reconnect after unplugging or restarting the phone. The USB build uses this local address.

```properties
headupApiBaseUrl=http://127.0.0.1:8000/
```

To build that variant without changing local.properties, run `..\gradlew.bat :app:assembleDebug "-PheadupApiBaseUrl=http://127.0.0.1:8000/"` from the Android app folder.
With test dependencies installed, run `python scripts/check_account_flow.py` to test two local HTTP server launches, SQLite persistence, family membership, password rotation and sync using an isolated database.

For a production PostgreSQL deployment, install the PostgreSQL driver as well:

```powershell
pip install -r requirements-postgres.txt
```

## API

`POST /api/v1/auth/register` creates an account.
`POST /api/v1/auth/login` returns a 30 minute JWT token.
`POST /api/v1/auth/guest` creates or reuses a de-identified backend guest account for one device.
`GET /api/v1/auth/me` returns the current authenticated account.
`PATCH /api/v1/users/me` accepts a display name, email or password. Changing either credential requires `current_password` and invalidates all old tokens. Guests cannot edit credentials. Changing only a display name keeps existing sessions active.
`GET /api/v1/users` lists all registered and guest accounts for admin users.
`POST /api/v1/reports/sync` accepts authenticated daily Heads Up reports and stores them in the database.
`GET /api/v1/reports` lists all synced posture reports for admin users.
`POST /api/v1/records/sync` remains as a legacy compatibility endpoint.

Daily reports are tied to the authenticated JWT user on the server. The Android client does not send or choose `user_id`.

New clients send a UUID `batch_id` with each partial daily report. Replaying the same batch for the same account does not duplicate it. Legacy uploads without a batch ID keep append behavior. Upgrade the server before distributing the updated app. Startup adds `users.session_version` with a default of zero on older databases.

For isolated tests install `requirements-test.txt`, set `DATABASE_URL=sqlite+aiosqlite:///:memory:` and a temporary `SECRET_KEY`, then run `python -m unittest discover -s tests`.

## Admin Account

Set these values in `.env` before starting the API:

```env
ADMIN_EMAIL=admin@headup.local
ADMIN_PASSWORD=change-this-admin-password
ADMIN_SUBSCRIPTION_TIER=admin
```

Startup creates the first administrator only if no administrator exists and the configured email is unused. It never promotes an existing account or rewrites an administrator profile.

## Viewing All User Data

Open [the member dashboard](http://127.0.0.1:8000/dashboard) or [the isolated example](http://127.0.0.1:8000/dashboard#preview). The example uses generated records in the browser and never writes to the database.

On a configured Windows development computer, run `開啟數據中心.cmd` next to this README. If no administrator exists, the local console prompts for a new, separate email and password. No web endpoint can bootstrap an administrator. If setting up a fresh backend, run `start_dev_backend.ps1` first. Use the same environment and SQLite database for the launcher and API.

System administrators can search all members, filter by day, inspect reports, open shared samples by hour, and export the matching rows to CSV. Family managers can view only their family's summaries and report batches. The browser keeps the login token in memory. Closing or reloading the page requires signing in again.

Automatic uploads contain summaries. Signed-in, registered members can use **Settings → Data management → Share details** for a one-time upload or removal of their own server samples. This leaves the original local readings and summary reports intact. There is no automatic upload of historical samples. Use HTTPS for remote deployments.

The dashboard uses the device's calendar day. Daily totals sum the four posture states across modes and include unknown time. With no daily mode aggregate it falls back to the durations of explicitly shared samples for that member and date. Unmeasured time stays unavailable. The safety percentage excludes unknown time. The hourly chart uses the sample timestamp and the offset for that timestamp in the device time zone at sharing. This is Head Up monitoring time, not system-wide screen time.

Open `http://127.0.0.1:8000/download` to download the current debug demo APK from the backend website. If other phones are on the same Wi-Fi or hotspot, use your Windows IP instead, for example `http://172.20.10.5:8000/download`.

Open `http://127.0.0.1:8000/docs`, call `POST /api/v1/auth/login` with the seeded admin account, click **Authorize**, paste the JWT as `Bearer <token>`, then call:

- `GET /api/v1/users` to see every registered and guest user.
- `GET /api/v1/reports` to see all synced posture reports.

Guest users appear with `role = guest` and an email like `guest-xxxxxxxx@guest.headup.local`.

## APK Distribution

For demos, run `:app:assembleDebug`, keep the backend running, and share:

```text
http://YOUR_WINDOWS_IP:8000/download
```

For public release, create a signed release APK or Android App Bundle. Do not commit keystores or signing passwords to Git.

For a public website deployment, see `DEPLOYMENT.md`.
