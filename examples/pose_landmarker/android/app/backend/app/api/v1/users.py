import uuid

from fastapi import APIRouter, Depends, HTTPException, status
from sqlalchemy import select, update
from sqlalchemy.exc import IntegrityError, SQLAlchemyError
from sqlalchemy.ext.asyncio import AsyncSession

from app.database import get_db_session
from app.dependencies import get_current_admin_user, get_current_user
from app.models import User
from app.schemas import UserRead, UserUpdate
from app.api.v1.mail_auth import ConfirmedChanges, consume, forget_verification, mail_ready, mark_verified
from app.security import hash_password, verify_password

router = APIRouter(prefix="/users", tags=["users"])


@router.get("/me", response_model=UserRead)
async def read_my_account(
    current_user: User = Depends(get_current_user),
) -> User:
    return current_user


@router.patch("/me", response_model=UserRead)
async def update_my_account(
    payload: ConfirmedChanges,
    session: AsyncSession = Depends(get_db_session),
    current_user: User = Depends(get_current_user),
) -> User:
    if current_user.role == "guest":
        raise HTTPException(status_code=403, detail="Registered account required")
    changes = {}
    email_changed = payload.email is not None and payload.email.lower() != current_user.email
    if payload.email or payload.password:
        if not payload.current_password or not verify_password(
            payload.current_password.get_secret_value(), current_user.hashed_password
        ):
            raise HTTPException(status_code=403, detail="Incorrect current password")
        if payload.email:
            changes["email"] = payload.email.lower()
        if payload.password:
            if payload.password == payload.current_password:
                raise HTTPException(status_code=422, detail="Choose a different password")
            changes["hashed_password"] = hash_password(payload.password.get_secret_value())
        changes["session_version"] = current_user.session_version + 1
    if payload.display_name is not None:
        changes["display_name"] = payload.display_name.strip()

    if email_changed and mail_ready():
        if not payload.email_code:
            raise HTTPException(428, "Verify new email first")
        await consume(session, current_user, changes["email"], "change", payload.email_code)

    try:
        result = await session.execute(
            update(User)
            .where(User.id == current_user.id, User.session_version == current_user.session_version)
            .values(**changes)
        )
        if result.rowcount != 1:
            await session.rollback()
            raise HTTPException(status_code=401, detail="Sign in again")
        if email_changed:
            await forget_verification(session, current_user.id)
            if mail_ready():
                await mark_verified(session, current_user.id, changes["email"])
        await session.commit()
        await session.refresh(current_user)
    except IntegrityError as exc:
        await session.rollback()
        raise HTTPException(status_code=status.HTTP_409_CONFLICT, detail="Email already registered") from exc
    except SQLAlchemyError as exc:
        await session.rollback()
        raise HTTPException(status_code=status.HTTP_500_INTERNAL_SERVER_ERROR, detail="Unable to update account") from exc

    return current_user


@router.get("", response_model=list[UserRead])
async def list_users(
    session: AsyncSession = Depends(get_db_session),
    _: User = Depends(get_current_admin_user),
) -> list[User]:
    result = await session.execute(select(User).order_by(User.email))
    return list(result.scalars().all())


@router.patch("/{user_id}", response_model=UserRead)
async def admin_update_user(
    user_id: uuid.UUID,
    payload: UserUpdate,
    session: AsyncSession = Depends(get_db_session),
    _: User = Depends(get_current_admin_user),
) -> User:
    result = await session.execute(select(User).where(User.id == user_id))
    user = result.scalar_one_or_none()
    if user is None:
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="User not found")

    if payload.email is not None:
        if payload.email.lower() != user.email:
            await forget_verification(session, user.id)
        user.email = payload.email.lower()
    if payload.password is not None:
        user.hashed_password = hash_password(payload.password)
    if payload.display_name is not None:
        user.display_name = payload.display_name
    if payload.subscription_tier is not None:
        user.subscription_tier = payload.subscription_tier
    if payload.role is not None:
        user.role = payload.role
    if payload.email or payload.password or payload.role:
        user.session_version += 1
    if payload.family_id is not None:
        user.family_id = payload.family_id

    try:
        await session.commit()
        await session.refresh(user)
    except IntegrityError as exc:
        await session.rollback()
        raise HTTPException(status_code=status.HTTP_409_CONFLICT, detail="Email already registered") from exc
    except SQLAlchemyError as exc:
        await session.rollback()
        raise HTTPException(status_code=status.HTTP_500_INTERNAL_SERVER_ERROR, detail="Unable to update user") from exc

    return user
