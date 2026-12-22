from fastapi import APIRouter

from app.api.v1 import analytics, auth, backups, challenge, family, live, records, reports, sessions, users

api_router = APIRouter(prefix="/api/v1")
api_router.include_router(auth.router)
api_router.include_router(family.router)
api_router.include_router(users.router)
api_router.include_router(reports.router)
api_router.include_router(records.router)
api_router.include_router(challenge.router)
api_router.include_router(analytics.router)
api_router.include_router(sessions.router)
api_router.include_router(live.router)
api_router.include_router(backups.router)
