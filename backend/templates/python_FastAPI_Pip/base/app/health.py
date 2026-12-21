import asyncio
import inspect

from fastapi import APIRouter, Request
from fastapi.responses import JSONResponse
from starlette.concurrency import run_in_threadpool

router = APIRouter(tags=["health"])

CHECK_TIMEOUT_SECONDS = 2


@router.get("/health")
async def live() -> dict[str, str]:
    return {"status": "UP"}


@router.get("/health/ready")
async def ready(request: Request) -> JSONResponse:
    results: dict[str, str] = {}
    healthy = True
    for name, check in request.app.state.readiness.items():
        try:
            pending = check() if inspect.iscoroutinefunction(check) else run_in_threadpool(check)
            await asyncio.wait_for(pending, timeout=CHECK_TIMEOUT_SECONDS)
            results[name] = "UP"
        except Exception as error:
            healthy = False
            results[name] = str(error) or type(error).__name__
    return JSONResponse(
        {"status": "UP" if healthy else "DOWN", "dependencies": results},
        status_code=200 if healthy else 503,
    )
