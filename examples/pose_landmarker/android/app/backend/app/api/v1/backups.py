"""Private, revisioned backup store, independent of family and analytics sharing."""
import hashlib
import hmac
import json
import os
import time
import uuid
from typing import Annotated, Literal

from cryptography.exceptions import InvalidTag
from cryptography.hazmat.primitives.ciphers.aead import AESGCM
from fastapi import APIRouter, Depends, HTTPException, Path, Request, Response
from pydantic import BaseModel, ConfigDict, Field
from sqlalchemy import BigInteger, ForeignKey, LargeBinary, String, Text, delete, func, select, update
from sqlalchemy.exc import IntegrityError
from sqlalchemy.ext.asyncio import AsyncSession
from sqlalchemy.orm import Mapped, mapped_column

from app.config import get_settings
from app.database import Base, get_db_session
from app.dependencies import get_cloud_user
from app.models import User


class BackupHead(Base):
    __tablename__ = "backup_heads"
    owner: Mapped[uuid.UUID] = mapped_column(ForeignKey("users.id", ondelete="CASCADE"), primary_key=True)
    revision: Mapped[uuid.UUID]
    manifest: Mapped[str] = mapped_column(Text)
    saved_ms: Mapped[int] = mapped_column(BigInteger)


class BackupChunk(Base):
    __tablename__ = "backup_chunks"
    owner: Mapped[uuid.UUID] = mapped_column(ForeignKey("users.id", ondelete="CASCADE"), primary_key=True)
    digest: Mapped[str] = mapped_column(String(64), primary_key=True)
    sealed: Mapped[bytes] = mapped_column(LargeBinary)
    created_ms: Mapped[int] = mapped_column(BigInteger)


MAX_BYTES = 1024 * 1024
MAX_CHUNKS = 16384
SHA = r"^[a-f0-9]{64}$"


class Part(BaseModel):
    model_config = ConfigDict(extra="forbid")
    kind: Literal["progress", "posture_records", "monitoring_sessions", "posture_windows",
                  "daily_posture_aggregates", "reminder_events", "challenge_enrollments", "education_profiles"]
    digest: str = Field(pattern=SHA)
    rows: int = Field(ge=1, le=2000)


class Manifest(BaseModel):
    model_config = ConfigDict(extra="forbid")
    version: Literal[1]
    revision: uuid.UUID | None = None
    parts: list[Part] = Field(min_length=1, max_length=MAX_CHUNKS)


def private(response: Response, user: User = Depends(get_cloud_user)) -> uuid.UUID:
    if user.role == "guest":
        raise HTTPException(403, "Registered account required")
    response.headers["Cache-Control"] = "private, no-store"
    return user.id


def cipher(owner: uuid.UUID) -> AESGCM:
    settings = get_settings()
    secret = settings.backup_encryption_key or settings.secret_key
    key = hmac.digest(secret.encode(), b"headup-backup-v1" + owner.bytes, "sha256")
    return AESGCM(key)


def now_ms():
    return time.time_ns() // 1_000_000


def conflict():
    return HTTPException(409, "Newer cloud save exists or save was removed. Refresh before continuing.")


router = APIRouter(prefix="/backups", tags=["private backup"])
DB = Annotated[AsyncSession, Depends(get_db_session)]
Owner = Annotated[uuid.UUID, Depends(private)]
Digest = Annotated[str, Path(pattern=SHA)]


@router.get("")
async def head(session: DB, owner: Owner):
    item = await session.get(BackupHead, owner)
    if not item:
        return {"version": 1, "revision": None, "saved_ms": 0, "parts": []}
    return {"version": 1, "revision": item.revision, "saved_ms": item.saved_ms, "parts": json.loads(item.manifest)}


@router.put("/chunks/{digest}")
async def upload(digest: Digest, request: Request, session: DB, owner: Owner):
    # Never decompress an untrusted archive on the server.
    data = bytearray()
    async for block in request.stream():
        if len(data) + len(block) > MAX_BYTES:
            raise HTTPException(413, "Chunk too large")
        data.extend(block)
    if not data or hashlib.sha256(data).hexdigest() != digest:
        raise HTTPException(422, "Invalid checksum")
    if await session.get(BackupChunk, (owner, digest)):
        return {"stored": False}
    n = await session.scalar(select(func.count()).select_from(BackupChunk).where(BackupChunk.owner == owner))
    if n >= MAX_CHUNKS * 2:
        raise HTTPException(413, "Backup storage limit reached")
    nonce = os.urandom(12)
    sealed = nonce + cipher(owner).encrypt(nonce, bytes(data), digest.encode())
    session.add(BackupChunk(owner=owner, digest=digest, sealed=sealed, created_ms=now_ms()))
    try:
        await session.commit()
    except IntegrityError:
        await session.rollback()
        if await session.get(BackupChunk, (owner, digest)):
            return {"stored": False}
        raise conflict()
    return {"stored": True}


@router.get("/chunks/{digest}")
async def download(digest: Digest, session: DB, owner: Owner):
    chunk = await session.get(BackupChunk, (owner, digest))
    if not chunk:
        raise HTTPException(404, "Backup chunk unavailable")
    try:
        data = cipher(owner).decrypt(chunk.sealed[:12], chunk.sealed[12:], digest.encode())
    except InvalidTag as error:
        raise HTTPException(503, "Cannot decrypt backup") from error
    return Response(data, media_type="application/octet-stream", headers={"Cache-Control": "private, no-store"})


@router.post("")
async def publish(body: Manifest, session: DB, owner: Owner):
    digests = {part.digest for part in body.parts}
    if len(digests) != len(body.parts) or sum(p.kind == "progress" for p in body.parts) != 1:
        raise HTTPException(422, "Expected unique chunks and one progress chunk")
    revision = uuid.uuid4()
    saved_ms = now_ms()
    values = dict(revision=revision, saved_ms=saved_ms, manifest=json.dumps([p.model_dump() for p in body.parts]))
    # Lock the user's current head first. A failed upload or a stale second
    # device must never replace the previous complete restore point.
    try:
        await session.execute(select(User.id).where(User.id == owner).with_for_update())
        if body.revision is None:
            session.add(BackupHead(owner=owner, **values))
            await session.flush()
        else:
            result = await session.execute(update(BackupHead).where(
                BackupHead.owner == owner, BackupHead.revision == body.revision).values(**values))
            if result.rowcount != 1:
                raise conflict()
        available = dict((await session.execute(select(BackupChunk.digest, BackupChunk.created_ms)
                                                 .where(BackupChunk.owner == owner))).all())
        if not digests.issubset(available):
            raise HTTPException(422, "Missing backup chunks")
        expired = [k for k, t in available.items() if k not in digests and t < saved_ms - 86400000]
        for start in range(0, len(expired), 400):
            await session.execute(delete(BackupChunk).where(
                BackupChunk.owner == owner, BackupChunk.digest.in_(expired[start:start + 400])))
        await session.commit()
    except IntegrityError as error:
        await session.rollback()
        raise conflict() from error
    return {"revision": revision, "saved_ms": saved_ms}


@router.delete("")
async def remove(session: DB, owner: Owner, revision: uuid.UUID | None = None):
    await session.execute(select(User.id).where(User.id == owner).with_for_update())
    if revision is not None:
        result = await session.execute(delete(BackupHead).where(
            BackupHead.owner == owner, BackupHead.revision == revision))
        if result.rowcount != 1:
            raise conflict()
    elif await session.get(BackupHead, owner):
        raise conflict()
    await session.execute(delete(BackupChunk).where(BackupChunk.owner == owner))
    await session.commit()
    return {"deleted": True}
