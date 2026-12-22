"""Consented, latest-only presence. No camera images or biometric landmarks."""
import hashlib
import secrets
import time
import uuid
from datetime import date, datetime, timedelta, timezone
from typing import Annotated, Literal

from fastapi import APIRouter, Depends, HTTPException, Response
from pydantic import BaseModel, ConfigDict, Field, SecretStr, model_validator
from sqlalchemy import JSON, BigInteger, ForeignKey, delete, select, update
from sqlalchemy.dialects.postgresql import insert as pg_insert
from sqlalchemy.dialects.sqlite import insert as sqlite_insert
from sqlalchemy.ext.asyncio import AsyncSession
from sqlalchemy.orm import Mapped, mapped_column

from app.database import Base, get_db_session
from app.dependencies import dashboard_viewer, get_cloud_user, get_current_user
from app.models import User

router = APIRouter(prefix="/live", tags=["presence"])
DB = Annotated[AsyncSession, Depends(get_db_session)]
Publisher = Annotated[User, Depends(get_cloud_user)]
TTL = 30


class Presence(Base):
    __tablename__ = "presence"
    user_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("users.id", ondelete="CASCADE"), primary_key=True)
    shared_family: Mapped[uuid.UUID | None]
    version: Mapped[int]
    publisher: Mapped[str]
    seen: Mapped[int] = mapped_column(BigInteger, index=True)
    payload: Mapped[dict] = mapped_column(JSON)


class Consent(BaseModel):
    confirmed: Literal[True]


class Reading(BaseModel):
    model_config = ConfigDict(extra="forbid")
    zone: Literal["SAFE", "WARNING", "DANGER"]
    angle: int = Field(ge=-360, le=360)
    neck: int = Field(ge=-360, le=360)
    shoulder: int = Field(ge=-360, le=360)
    distance: int | None = Field(default=None, ge=0, le=10000)


class Pulse(BaseModel):
    model_config = ConfigDict(extra="forbid")
    publisher: SecretStr
    day: date
    offset: int = Field(ge=-720, le=840)
    monitoring: bool
    seconds: int = Field(ge=0, le=86400)
    safe: int = Field(ge=0, le=86400000)
    warning: int = Field(ge=0, le=86400000)
    danger: int = Field(ge=0, le=86400000)
    unknown: int = Field(ge=0, le=86400000)
    reading: Reading | None = None

    @model_validator(mode="after")
    def valid_measurement(self):
        if self.safe + self.warning + self.danger + self.unknown > 86400000:
            raise ValueError("Duration exceeds one day")
        if not self.monitoring and (self.reading or self.seconds):
            raise ValueError("Idle device cannot submit readings")
        return self


def fingerprint(token: str):
    return hashlib.sha256(token.encode()).hexdigest()


@router.put("/sharing")
async def enable(payload: Consent, user: Publisher, session: DB):
    token = secrets.token_urlsafe(32)
    values = dict(publisher=fingerprint(token), version=user.session_version,
                  shared_family=user.family_id, seen=0, payload={})
    insert = pg_insert if session.get_bind().dialect.name == "postgresql" else sqlite_insert
    await session.execute(insert(Presence).values(user_id=user.id, **values)
                          .on_conflict_do_update(index_elements=["user_id"], set_=values))
    await session.commit()
    return {"publisher": token}


@router.delete("/sharing", status_code=204)
async def disable(session: DB, user: User = Depends(get_current_user)):
    await session.execute(delete(Presence).where(Presence.user_id == user.id))
    await session.commit()
    return Response(status_code=204)


@router.post("/pulse", status_code=204)
async def pulse(payload: Pulse, user: Publisher, session: DB):
    now = int(time.time())
    local = datetime.fromtimestamp(now, timezone(timedelta(minutes=payload.offset)))
    if abs((payload.day - local.date()).days) > 1:
        raise HTTPException(422, "Check device date")
    changed = await session.execute(
        update(Presence).where(
            Presence.user_id == user.id, Presence.version == user.session_version,
            Presence.publisher == fingerprint(payload.publisher.get_secret_value()),
        ).values(seen=now, payload=payload.model_dump(mode="json", exclude={"publisher", "offset"}))
    )
    if changed.rowcount != 1:
        raise HTTPException(409, "Sharing disabled or replaced")
    await session.commit()
    return Response(status_code=204)


async def current_presence(session: AsyncSession, viewer: User):
    now = int(time.time())
    query = select(Presence).join(User, User.id == Presence.user_id).where(
        Presence.version == User.session_version)
    if viewer.role != "admin":
        query = query.where(User.family_id == viewer.family_id, Presence.shared_family == viewer.family_id)
    result = {}
    for p in await session.scalars(query):
        active = 0 <= now - p.seen < TTL
        result[str(p.user_id)] = {
            "status": ("monitoring" if p.payload.get("monitoring") else "online") if active else "offline",
            "seen": p.seen or None, **(p.payload if active else {}),
        }
    return result


@router.get("")
async def live_members(session: DB, response: Response, viewer: User = Depends(dashboard_viewer)):
    response.headers["Cache-Control"] = "private, no-store"
    return await current_presence(session, viewer)
