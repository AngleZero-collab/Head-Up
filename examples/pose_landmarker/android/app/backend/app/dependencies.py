import uuid

from fastapi import Depends, HTTPException, status
from fastapi.security import OAuth2PasswordBearer
from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from app.database import get_db_session
from app.models import User
from app.security import decode_access_token

oauth2_scheme = OAuth2PasswordBearer(tokenUrl="/api/v1/auth/login")


async def get_current_user(
    token: str = Depends(oauth2_scheme),
    session: AsyncSession = Depends(get_db_session),
) -> User:
    credentials_error = HTTPException(
        status_code=status.HTTP_401_UNAUTHORIZED,
        detail="Could not validate credentials",
        headers={"WWW-Authenticate": "Bearer"},
    )
    try:
        subject, version = decode_access_token(token)
        user_id = uuid.UUID(subject)
    except (ValueError, TypeError) as exc:
        raise credentials_error from exc

    result = await session.execute(select(User).where(User.id == user_id))
    user = result.scalar_one_or_none()
    if user is None or user.session_version != version:
        raise credentials_error
    return user


async def get_cloud_user(
    current_user: User = Depends(get_current_user),
    session: AsyncSession = Depends(get_db_session),
) -> User:
    from app.config import get_settings
    if current_user.role == "guest":
        raise HTTPException(403, "Registered account required")
    if get_settings().cloud_mode:
        from app.api.v1.mail_auth import is_verified
        if not await is_verified(session, current_user):
            raise HTTPException(403, "Verify your email first")
    return current_user


async def get_current_admin_user(
    current_user: User = Depends(get_current_user),
) -> User:
    if current_user.role != "admin":
        raise HTTPException(
            status_code=status.HTTP_403_FORBIDDEN,
            detail="Admin privileges required",
        )
    return current_user


async def get_current_family_manager(
    current_user: User = Depends(get_current_user),
) -> User:
    if current_user.role == "admin":
        return current_user
    if (
        current_user.subscription_tier == "family"
        and current_user.role == "family_manager"
        and current_user.family_id is not None
    ):
        return current_user
    raise HTTPException(
        status_code=status.HTTP_403_FORBIDDEN,
        detail="Family manager privileges required",
    )


async def dashboard_viewer(
    viewer: User = Depends(get_current_family_manager),
    _: User = Depends(get_cloud_user),
) -> User:
    return viewer
