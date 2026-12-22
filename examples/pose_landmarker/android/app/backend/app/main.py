from contextlib import asynccontextmanager
import uuid

from fastapi import FastAPI, Request
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse
from fastapi.middleware.cors import CORSMiddleware
from sqlalchemy import inspect, select, text

from app.api.v1.router import api_router
from app.config import get_settings
from app.dashboard import router as dashboard_router
from app.database import AsyncSessionLocal, Base, engine
from app.models import Family, User
from app.security import hash_password


@asynccontextmanager
async def lifespan(app: FastAPI):
    async with engine.begin() as connection:
        if connection.dialect.name == "postgresql":
            await connection.execute(text("SELECT pg_advisory_xact_lock(181307146)"))
        await connection.run_sync(Base.metadata.create_all)
        await connection.run_sync(ensure_user_account_columns)
        await seed_admin_account(connection)
    try:
        yield
    finally:
        await engine.dispose()


def ensure_user_account_columns(connection) -> None:
    columns = {column["name"] for column in inspect(connection).get_columns("users")}
    if "session_version" not in columns:
        connection.execute(text("ALTER TABLE users ADD COLUMN session_version INTEGER NOT NULL DEFAULT 0"))
    if "subscription_tier" not in columns:
        connection.execute(
            text("ALTER TABLE users ADD COLUMN subscription_tier VARCHAR(32) NOT NULL DEFAULT 'individual'")
        )
    if "role" not in columns:
        connection.execute(
            text("ALTER TABLE users ADD COLUMN role VARCHAR(32) NOT NULL DEFAULT 'user'")
        )
    if "display_name" not in columns:
        connection.execute(text("ALTER TABLE users ADD COLUMN display_name VARCHAR(100)"))
    if "family_id" not in columns:
        if connection.dialect.name == "postgresql":
            connection.execute(
                text("ALTER TABLE users ADD COLUMN family_id UUID REFERENCES families(id) ON DELETE SET NULL")
            )
        else:
            connection.execute(text("ALTER TABLE users ADD COLUMN family_id CHAR(32)"))
    connection.execute(
        text("UPDATE users SET subscription_tier = 'individual' WHERE subscription_tier = 'free'")
    )


async def seed_admin_account(connection) -> None:
    if not settings.admin_email or not settings.admin_password:
        return

    email = settings.admin_email.lower()
    # Bootstrap only. An existing user must never gain admin rights by matching
    # an email address, nor should changing the admin email recreate that account.
    result = await connection.execute(
        select(User.id).where((User.email == email) | (User.role == "admin")).limit(1)
    )
    existing_user_id = result.scalar_one_or_none()
    if existing_user_id is None:
        await connection.execute(
            User.__table__.insert().values(
                id=uuid.uuid4(),
                email=email,
                display_name="Heads Up Admin",
                hashed_password=hash_password(settings.admin_password),
                subscription_tier=settings.admin_subscription_tier,
                role="admin",
            )
        )


settings = get_settings()
app = FastAPI(title="Heads Up API", version="1.1.0", lifespan=lifespan,
              openapi_url=None if settings.cloud_mode else "/openapi.json")


@app.middleware("http")
async def protect_private_responses(request: Request, call_next):
    response = await call_next(request)
    if request.url.path.startswith("/api/"):
        response.headers["Cache-Control"] = "private, no-store"
    return response

if settings.cors_origins:
    app.add_middleware(
        CORSMiddleware,
        allow_origins=settings.cors_origins,
        allow_credentials=True,
        allow_methods=["*"],
        allow_headers=["*"],
    )

app.include_router(api_router)
app.include_router(dashboard_router)


@app.exception_handler(RequestValidationError)
async def validation_error(_: Request, exc: RequestValidationError) -> JSONResponse:
    # FastAPI otherwise echoes the submitted body, including plaintext passwords.
    details = [{k: error[k] for k in ("loc", "msg", "type")} for error in exc.errors()]
    return JSONResponse(status_code=422, content={"detail": details})


@app.get("/health")
async def health() -> dict[str, str]:
    async with AsyncSessionLocal() as session:
        await session.execute(select(User.id).limit(1))
    return {"status": "ok"}
