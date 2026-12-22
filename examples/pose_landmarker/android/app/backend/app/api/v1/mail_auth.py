"""Short-lived email confirmations, scoped to a single account and purpose."""
import hashlib
import hmac
import logging
import secrets
import smtplib
import ssl
import time
import uuid
from email.message import EmailMessage
from typing import Annotated

from fastapi import APIRouter, BackgroundTasks, Depends, HTTPException, Request
from pydantic import BaseModel, ConfigDict, EmailStr, Field, SecretStr
from sqlalchemy import BigInteger, ForeignKey, String, delete, select, update
from sqlalchemy.dialects.postgresql import insert as pg_insert
from sqlalchemy.dialects.sqlite import insert as sqlite_insert
from sqlalchemy.ext.asyncio import AsyncSession
from sqlalchemy.orm import Mapped, mapped_column

from app.config import get_settings
from app.database import Base, get_db_session
from app.dependencies import get_current_user
from app.models import User
from app.schemas import MyAccountUpdate
from app.security import hash_password, verify_password

router = APIRouter()
DB = Annotated[AsyncSession, Depends(get_db_session)]
Account = Annotated[User, Depends(get_current_user)]
CODE_LIFETIME = 600
MAX_TRIES = 5
INVALID = "Invalid or expired code"


class EmailVerification(Base):
    __tablename__ = "email_verifications"
    user_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("users.id", ondelete="CASCADE"), primary_key=True)
    address: Mapped[str] = mapped_column(String(255))
    verified_at: Mapped[int] = mapped_column(BigInteger)


class EmailChallenge(Base):
    __tablename__ = "email_challenges"
    user_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("users.id", ondelete="CASCADE"), primary_key=True)
    purpose: Mapped[str] = mapped_column(String(16), primary_key=True)
    digest: Mapped[str] = mapped_column(String(64))
    expires_at: Mapped[int] = mapped_column(BigInteger)
    attempts_left: Mapped[int]


class MailLimit(Base):
    __tablename__ = "mail_limits"
    bucket: Mapped[str] = mapped_column(String(64), primary_key=True)
    expires_at: Mapped[int] = mapped_column(BigInteger, index=True)
    count: Mapped[int]


class MailAddress(BaseModel):
    model_config = ConfigDict(extra="forbid")
    email: EmailStr


class EmailTarget(BaseModel):
    model_config = ConfigDict(extra="forbid")
    email: EmailStr | None = None
    current_password: SecretStr | None = Field(default=None, max_length=128)


class Confirmation(BaseModel):
    model_config = ConfigDict(extra="forbid")
    code: SecretStr = Field(min_length=8, max_length=8)


class PasswordReset(MailAddress, Confirmation):
    password: SecretStr = Field(min_length=8, max_length=128)


class ConfirmedChanges(MyAccountUpdate):
    email_code: SecretStr | None = Field(default=None, min_length=8, max_length=8)


def mail_ready() -> bool:
    config = get_settings()
    return bool(config.smtp_host and config.smtp_from)


def send_email(address: str, purpose: str, code: str):
    config = get_settings()
    message = EmailMessage()
    reset = purpose == "reset"
    message["Subject"] = "Head Up · 重設密碼 / Reset password" if reset else "Head Up · 驗證信箱 / Verify email"
    message["From"] = config.smtp_from
    message["To"] = address
    message.set_content(
        f"Head Up {'重設密碼' if reset else '信箱驗證'}碼為 {code}，10 分鐘內有效。"
        "請勿分享驗證碼。若非您本人操作，請忽略此信。\n\n"
        "This code expires in 10 minutes. Do not share it. Ignore this email if you did not request it."
    )
    context = ssl.create_default_context()
    try:
        server = (smtplib.SMTP_SSL(config.smtp_host, config.smtp_port, timeout=12, context=context)
                  if config.smtp_ssl else smtplib.SMTP(config.smtp_host, config.smtp_port, timeout=12))
        with server:
            if not config.smtp_ssl:
                server.starttls(context=context)
            if config.smtp_username:
                server.login(config.smtp_username, config.smtp_password or "")
            server.send_message(message)
    except (OSError, smtplib.SMTPException, ValueError):
        # Never log SMTP replies, recipient addresses, credentials or codes.
        logging.getLogger(__name__).warning("Head Up mail delivery failed")


def digest(value: str) -> str:
    return hmac.new(get_settings().secret_key.encode(), value.encode(), hashlib.sha256).hexdigest()


def proof(user: User, address: str, purpose: str, code: str) -> str:
    return digest(f"confirmation:{user.id}:{user.session_version}:{purpose}:{address}:{code}")


def insert(session, model):
    return (pg_insert if session.get_bind().dialect.name == "postgresql" else sqlite_insert)(model.__table__)


async def allow_request(session: DB, request: Request, address: str, purpose: str, owner=None) -> bool:
    if not mail_ready():
        raise HTTPException(503, "Email delivery unavailable")
    now = int(time.time())
    ip = request.client.host if request.client else "unknown"
    limits = [(f"ip:{ip}", 3600, 60), (f"address:{purpose}:{address}", 3600, 5),
              (f"cooldown:{purpose}:{address}", 60, 1)]
    if owner:
        limits.append((f"user:{owner}", 3600, 10))
    await session.execute(delete(MailLimit).where(MailLimit.expires_at <= now))
    for key, interval, cap in limits:
        result = await session.execute(insert(session, MailLimit).values(
            bucket=digest("rate:" + key), count=1, expires_at=now + interval,
        ).on_conflict_do_update(index_elements=["bucket"], set_={"count": MailLimit.count + 1},
                                where=MailLimit.count < cap))
        if not result.rowcount:
            await session.commit()
            return False
    return True


async def issue(session: DB, user: User, address: str, purpose: str, tasks: BackgroundTasks):
    code = f"{secrets.randbelow(100_000_000):08d}"
    values = dict(digest=proof(user, address, purpose, code), expires_at=int(time.time()) + CODE_LIFETIME,
                  attempts_left=MAX_TRIES)
    await session.execute(insert(session, EmailChallenge).values(
        user_id=user.id, purpose=purpose, **values,
    ).on_conflict_do_update(index_elements=["user_id", "purpose"], set_=values))
    await session.commit()
    tasks.add_task(send_email, address, purpose, code)


async def consume(session: DB, user: User, address: str, purpose: str, code: SecretStr):
    # One atomic deletion. Concurrent successful attempts cannot reuse a challenge.
    valid = (EmailChallenge.user_id == user.id, EmailChallenge.purpose == purpose,
             EmailChallenge.expires_at > int(time.time()), EmailChallenge.attempts_left > 0)
    checked = proof(user, address, purpose, code.get_secret_value())
    result = await session.execute(delete(EmailChallenge).where(*valid, EmailChallenge.digest == checked))
    if result.rowcount != 1:
        await session.execute(update(EmailChallenge).where(*valid).values(attempts_left=EmailChallenge.attempts_left - 1))
        await session.commit()
        raise HTTPException(400, INVALID)


async def is_verified(session: DB, user: User) -> bool:
    return await session.scalar(select(EmailVerification.user_id).where(
        EmailVerification.user_id == user.id, EmailVerification.address == user.email,
    )) is not None


async def mark_verified(session: DB, user_id: uuid.UUID, address: str):
    values = dict(address=address, verified_at=int(time.time()))
    await session.execute(insert(session, EmailVerification).values(
        user_id=user_id, **values,
    ).on_conflict_do_update(index_elements=["user_id"], set_=values))


async def forget_verification(session: DB, user_id: uuid.UUID):
    await session.execute(delete(EmailVerification).where(EmailVerification.user_id == user_id))
    await session.execute(delete(EmailChallenge).where(EmailChallenge.user_id == user_id))


@router.get("/email/status")
async def email_status(session: DB, user: Account):
    return {"verified": await is_verified(session, user), "available": mail_ready(),
            "required": get_settings().cloud_mode}


@router.post("/email/request", status_code=202)
async def request_verification(payload: EmailTarget, request: Request, tasks: BackgroundTasks,
                               session: DB, user: Account):
    if user.role == "guest":
        raise HTTPException(403, "Registered account required")
    address = payload.email.lower() if payload.email else user.email
    purpose = "verify" if address == user.email else "change"
    if purpose == "change" and (not payload.current_password or not verify_password(
        payload.current_password.get_secret_value(), user.hashed_password
    )):
        raise HTTPException(403, "Current password required")
    if not await allow_request(session, request, address, purpose, user.id):
        raise HTTPException(429, "Please wait before requesting a new code")
    await issue(session, user, address, purpose, tasks)
    return {"accepted": True}


@router.post("/email/verify")
async def confirm_email(payload: Confirmation, session: DB, user: Account):
    if user.role == "guest":
        raise HTTPException(403, "Registered account required")
    await consume(session, user, user.email, "verify", payload.code)
    await mark_verified(session, user.id, user.email)
    await session.commit()
    return {"verified": True}


@router.post("/password/request", status_code=202)
async def request_reset(payload: MailAddress, request: Request, tasks: BackgroundTasks, session: DB):
    address = payload.email.lower()
    if await allow_request(session, request, address, "reset"):
        user = await session.scalar(select(User).where(User.email == address, User.role != "guest"))
        if user and await is_verified(session, user):
            await issue(session, user, address, "reset", tasks)
        else:
            await session.commit()
    return {"accepted": True}


@router.post("/password/reset")
async def reset_password(payload: PasswordReset, session: DB):
    address = payload.email.lower()
    user = await session.scalar(select(User).where(User.email == address, User.role != "guest"))
    if not user or not await is_verified(session, user):
        raise HTTPException(400, INVALID)
    await consume(session, user, address, "reset", payload.code)
    changed = await session.execute(update(User).where(
        User.id == user.id, User.session_version == user.session_version, User.email == address
    ).values(hashed_password=hash_password(payload.password.get_secret_value()), session_version=User.session_version + 1))
    if changed.rowcount != 1:
        await session.rollback()
        raise HTTPException(400, INVALID)
    await session.commit()
    return {"reset": True}
