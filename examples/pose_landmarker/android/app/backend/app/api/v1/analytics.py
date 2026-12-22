"""Member analytics. Daily mode totals, report batches, and samples are distinct grains."""
import uuid
from datetime import date, datetime, timedelta, timezone
from typing import Annotated, Literal

from fastapi import APIRouter, Depends, HTTPException, Query, Response
from pydantic import BaseModel, ConfigDict, Field
from sqlalchemy import Integer, case, cast, delete, func, select
from sqlalchemy.dialects.postgresql import insert as pg_insert
from sqlalchemy.dialects.sqlite import insert as sqlite_insert
from sqlalchemy.ext.asyncio import AsyncSession

from app.database import get_db_session
from app.dependencies import dashboard_viewer, get_cloud_user, get_current_user
from app.models import DailyReport, PostureAggregate, SharedSample, User


def no_store(response: Response):
    response.headers["Cache-Control"] = "private, no-store"


router = APIRouter(prefix="/analytics", tags=["analytics"], dependencies=[Depends(no_store)])
DB = Annotated[AsyncSession, Depends(get_db_session)]
Viewer = Annotated[User, Depends(dashboard_viewer)]
Account = Annotated[User, Depends(get_current_user)]
Zone = Literal["SAFE", "WARNING", "DANGER"]


class Sample(BaseModel):
    model_config = ConfigDict(extra="forbid", allow_inf_nan=False)

    sample_id: uuid.UUID
    timestamp_ms: int = Field(ge=0, le=4102444800000)
    offset_minutes: int = Field(ge=-720, le=840)
    duration_ms: int = Field(gt=0, le=60000)
    zone: Zone
    angle: int = Field(ge=-360, le=360)
    raw_angle: float = Field(ge=-360, le=360)
    neck_flexion: int = Field(ge=-360, le=360)
    shoulder_balance: int = Field(ge=-360, le=360)
    screen_distance_cm: int | None = Field(default=None, ge=0, le=10000)
    confidence: float = Field(ge=0, le=1)
    rapid_fall: bool
    source: Literal["foreground", "background", "other"]


class ShareRequest(BaseModel):
    model_config = ConfigDict(extra="forbid")

    confirmed: Literal[True]
    samples: list[Sample] = Field(min_length=1, max_length=500)


def registered(user: User):
    if user.role == "guest":
        raise HTTPException(403, "Registered account required")


@router.post("/samples")
async def share_samples(payload: ShareRequest, session: DB, user: User = Depends(get_cloud_user)):
    registered(user)
    values = []
    for sample in payload.samples:
        zone = timezone(timedelta(minutes=sample.offset_minutes))
        day = datetime.fromtimestamp(sample.timestamp_ms / 1000, zone).date()
        values.append(dict(user_id=user.id, record_date=day, **sample.model_dump()))
    insert = pg_insert if session.get_bind().dialect.name == "postgresql" else sqlite_insert
    statement = insert(SharedSample.__table__).on_conflict_do_nothing(index_elements=["user_id", "sample_id"])
    result = await session.execute(statement, values)
    await session.commit()
    return {"inserted": result.rowcount}


@router.delete("/samples")
async def remove_shared_samples(session: DB, user: Account):
    registered(user)
    result = await session.execute(delete(SharedSample).where(SharedSample.user_id == user.id))
    await session.commit()
    return {"deleted": result.rowcount}


def member_ids(viewer: User):
    query = select(User.id)
    if viewer.role != "admin":
        query = query.where(User.family_id == viewer.family_id)
    return query


def date_filter(model, start, end):
    if end < start:
        raise HTTPException(422, "Invalid date range")
    return model.record_date.between(start, end)


@router.get("/summary")
async def summary(session: DB, viewer: Viewer, start: date, end: date):
    allowed = member_ids(viewer)
    members = await session.execute(
        select(User.id, User.display_name, User.email, User.role, User.subscription_tier)
        .where(User.id.in_(allowed)).order_by(User.email)
    )
    days = {}

    def day_for(row):
        return days.setdefault((row.user_id, row.record_date), {
            "user_id": row.user_id, "date": row.record_date, "source": None,
            "safe": 0, "warning": 0, "danger": 0, "unknown": 0,
            "reminders": 0, "corrections": 0, "recovery": 0,
            "slouches": 0, "exp": 0, "points": 0, "longest": 0,
            "reports": 0, "aggregates": 0, "samples": 0, "intercept_sum": 0,
        })

    def grouped(model, *fields):
        return (select(model.user_id, model.record_date, *fields)
                .where(model.user_id.in_(allowed), date_filter(model, start, end))
                .group_by(model.user_id, model.record_date))

    a = PostureAggregate
    for row in await session.execute(grouped(
        a, func.count().label("n"), func.sum(a.green_seconds).label("green"),
        func.sum(a.yellow_seconds).label("yellow"), func.sum(a.red_seconds).label("red"),
        func.sum(a.unknown_seconds).label("unknown"), func.sum(a.reminder_count).label("alerts"),
        func.sum(a.successful_corrections).label("corrections"),
        func.sum(a.recovery_seconds_total).label("recovery"),
        func.sum(a.challenge_points).label("points"), func.max(a.longest_green_streak_seconds).label("longest"),
    )):
        day_for(row).update(source="aggregate", aggregates=row.n, safe=row.green * 1000,
                            warning=row.yellow * 1000, danger=row.red * 1000, unknown=row.unknown * 1000,
                            reminders=row.alerts, corrections=row.corrections, recovery=row.recovery,
                            points=row.points, longest=row.longest)

    r = DailyReport
    for row in await session.execute(grouped(
        r, func.count().label("n"), func.sum(r.slouch_count).label("slouches"), func.sum(r.pet_exp).label("exp"),
        func.sum(r.ai_intercept_rate).label("intercept_sum"),
    )):
        day_for(row).update(reports=row.n, slouches=row.slouches, exp=row.exp, intercept_sum=row.intercept_sum)

    if viewer.role == "admin":
        s = SharedSample
        zones = [func.sum(case((s.zone == z, s.duration_ms), else_=0)).label(z.lower())
                 for z in ("SAFE", "WARNING", "DANGER")]
        for row in await session.execute(grouped(s, func.count().label("n"), *zones)):
            day = day_for(row)
            day["samples"] = row.n
            # Never add individual samples on top of that member's daily totals.
            if not day["source"]:
                day.update(source="sample", safe=row.safe, warning=row.warning, danger=row.danger)

    return {"members": [dict(row) for row in members.mappings()], "days": list(days.values()),
            "can_read_samples": viewer.role == "admin"}


# Keep internal keys, credentials and device identifiers out of dashboard responses.
DETAIL_FIELDS = {
    "sample": (SharedSample, "sample_id timestamp_ms offset_minutes duration_ms zone angle raw_angle "
               "neck_flexion shoulder_balance screen_distance_cm confidence rapid_fall source"),
    "aggregate": (PostureAggregate, "id mode green_seconds yellow_seconds red_seconds unknown_seconds "
                  "raw_points challenge_points posture_score longest_green_streak_seconds green_streak_count "
                  "green_streak_total_seconds reminder_count successful_corrections recovery_seconds_total "
                  "scoring_version updated_at"),
    "report": (DailyReport, "id slouch_count ai_intercept_rate pet_exp"),
}


@router.get("/records")
async def records(session: DB, viewer: Viewer, start: date, end: date,
                  kind: Literal["sample", "aggregate", "report"],
                  member: uuid.UUID | None = None, zone: Zone | None = None,
                  hour: int | None = Query(None, ge=0, le=23),
                  offset: int = Query(0, ge=0), limit: int = Query(50, ge=1, le=500)):
    if kind == "sample" and viewer.role != "admin":
        raise HTTPException(403, "Admin privileges required for shared samples")
    if zone and kind != "sample":
        raise HTTPException(422, "Zone filter only applies to samples")
    model, fields = DETAIL_FIELDS[kind]
    allowed = member_ids(viewer)
    if member is not None:
        if await session.scalar(allowed.where(User.id == member)) is None:
            raise HTTPException(404, "Member unavailable")
        allowed = allowed.where(User.id == member)
    where = [model.user_id.in_(allowed), date_filter(model, start, end)]
    if zone:
        where.append(SharedSample.zone == zone)
    hourly = []
    if kind == "sample" and start == end:
        # Use each reading's supplied offset, not the time zone of the server.
        local_ms = SharedSample.timestamp_ms + SharedSample.offset_minutes * 60000
        hour_key = cast(((local_ms + 86400000) % 86400000) // 3600000, Integer)
        buckets = await session.execute(
            select(hour_key, func.sum(SharedSample.duration_ms)).where(*where).group_by(hour_key)
        )
        hourly = [0] * 24
        for index, duration in buckets:
            hourly[index] = duration
        if hour is not None:
            where.append(hour_key == hour)
    elif hour is not None:
        raise HTTPException(422, "Hour filter requires a single day of samples")
    count = await session.scalar(select(func.count()).select_from(model).where(*where))
    order = [model.record_date.desc(), model.user_id]
    if kind == "sample":
        order = [model.record_date.desc(), model.timestamp_ms.desc(), model.user_id, model.sample_id]
    else:
        order.append(model.id)
    result = await session.execute(
        select(model.user_id, model.record_date, *(getattr(model, key) for key in fields.split()))
        .where(*where).order_by(*order).offset(offset).limit(limit)
    )
    return {"total": count, "rows": [dict(row) for row in result.mappings()], "hourly": hourly}
