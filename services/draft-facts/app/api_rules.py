"""The shared API rules: /api/v1, a request id, and one shape for every error."""
import re
import uuid
from http import HTTPStatus

from fastapi import FastAPI, Request
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse
from starlette.exceptions import HTTPException

SAFE_ID = re.compile(r"[A-Za-z0-9_-]{1,64}")
CODES = {401: "unauthenticated", 403: "forbidden", 404: "not_found", 409: "conflict",
         415: "unsupported_type", 422: "validation_failed", 502: "unavailable", 503: "unavailable"}
MESSAGES = {401: "Sign in again.", 403: "You are not allowed to do this.", 404: "Not found.",
            422: "Check the information you entered."}


def _error(request: Request, status: int, message: str | None = None, headers=None) -> JSONResponse:
    body = {"code": CODES.get(status, "bad_request" if status < 500 else "internal_error"),
            "message": message or MESSAGES.get(status, "The request failed."),
            "requestId": request.state.request_id}
    return JSONResponse({"error": body}, status, headers)


def add_api_rules(app: FastAPI) -> None:
    @app.middleware("http")
    async def request_rules(request: Request, call_next):
        sent = request.headers.get("x-request-id", "")
        request.state.request_id = sent if SAFE_ID.fullmatch(sent) else "req_" + uuid.uuid4().hex
        # /api/v1/... is served by the same routes as /api/...
        path = request.scope["path"]
        if path.startswith("/api/v1/"):
            request.scope["path"] = "/api/" + path.removeprefix("/api/v1/")
        response = await call_next(request)
        response.headers["X-Request-Id"] = request.state.request_id
        return response

    @app.exception_handler(HTTPException)
    async def refused(request: Request, error: HTTPException):
        # The default detail is only the status name ("Not Found"); use our own wording for that.
        reason = error.detail if error.detail != HTTPStatus(error.status_code).phrase else None
        return _error(request, error.status_code, reason, error.headers)

    @app.exception_handler(RequestValidationError)
    async def invalid(request: Request, error: RequestValidationError):
        return _error(request, 422)
