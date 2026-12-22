"""Single-use, device-specific renewal grants, independent of the browser session."""
import hashlib
import secrets
import time
import uuid
from typing import Annotated

from fastapi import APIRouter, Depends, HTTPException, Response
from pydantic import BaseModel, SecretStr
from sqlalchemy import BigInteger, ForeignKey, delete, select, update
from sqlalchemy.ext.asyncio import AsyncSession
from sqlalchemy.orm import Mapped, mapped_column

from app.api.v1.auth import token_for_user
from app.database import Base, get_db_session
from app.models import User
from app.schemas import TokenResponse

router = APIRouter(prefix="/auth", tags=["sessions"])
DB = Annotated[AsyncSession, Depends(get_db_session)]
LIFETIME = 30 * 86400


class Grant(Base):
    __tablename__ = "mobile_grants"
    digest: Mapped[str] = mapped_column(primary_key=True)
    user_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("users.id", ondelete="CASCADE"), index=True)
    version: Mapped[int]
    expires: Mapped[int] = mapped_column(BigInteger, index=True)


class Renewal(BaseModel):
    refresh_token: SecretStr


def digest(value: str) -> str:
    return hashlib.sha256(value.encode()).hexdigest()


async def issue(session: AsyncSession, user: User) -> str:
    now = int(time.time())
    await session.execute(delete(Grant).where(Grant.expires <= now))
    value = secrets.token_urlsafe(48)
    session.add(Grant(digest=digest(value), user_id=user.id, version=user.session_version,
                      expires=now + LIFETIME))
    await session.commit()
    return value


@router.post("/refresh", response_model=TokenResponse)
async def refresh(payload: Renewal, session: DB):
    old = digest(payload.refresh_token.get_secret_value())
    now = int(time.time())
    user = await session.scalar(
        select(User).join(Grant, Grant.user_id == User.id).where(
            Grant.digest == old, Grant.expires > now, Grant.version == User.session_version,
            User.role != "guest",
        )
    )
    if user is None:
        raise HTTPException(401, "Sign in again")
    value = secrets.token_urlsafe(48)
    changed = await session.execute(
        update(Grant).where(Grant.digest == old).values(digest=digest(value))
    )
    if changed.rowcount != 1:
        raise HTTPException(401, "Sign in again")
    result = token_for_user(user)
    result.refresh_token = value
    await session.commit()
    return result


@router.post("/logout", status_code=204)
async def logout(payload: Renewal, session: DB):
    await session.execute(delete(Grant).where(Grant.digest == digest(payload.refresh_token.get_secret_value())))
    await session.commit()
    return Response(status_code=204)
