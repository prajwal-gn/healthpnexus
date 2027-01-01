import logging
import os
from pathlib import Path
from typing import Annotated, Literal

from fastapi import Depends, FastAPI, Header, HTTPException
from fastapi import Path as PathParam
from pydantic import BaseModel

from .api_rules import add_api_rules
from .auth import ClinicianOnly, User, keycloak_keys
from .extract import UnreadableReport, parse_lines, pdf_text
from .files import FileStorage
from .store import PostgresStore

log = logging.getLogger("uvicorn.error")
Id = Annotated[str, PathParam(pattern=r"^[A-Za-z0-9-]{1,64}$")]


class Decision(BaseModel):
    status: Literal["approved", "rejected"]


def create_app(verify: ClinicianOnly, files: FileStorage, store) -> FastAPI:
    app = FastAPI(title="Draft Facts")
    add_api_rules(app)

    def clinician(authorization: Annotated[str | None, Header()] = None) -> User:
        return verify(authorization)

    Clinician = Annotated[User, Depends(clinician)]

    @app.post("/api/patients/{patient_id}/documents/{document_id}/drafts", status_code=201)
    def extract(patient_id: Id, document_id: Id, user: Clinician):
        # Listing checks consent and tells us whether this is the latest version.
        document = next((d for d in files.documents(patient_id, user.token) if d["id"] == document_id), None)
        if document is None:
            raise HTTPException(404)
        if document["status"] != "current":
            raise HTTPException(409, "A newer version of this document exists")
        if document["contentType"] != "application/pdf":
            raise HTTPException(415, "Only typed PDF reports are supported")
        try:
            facts = parse_lines(pdf_text(files.content(patient_id, document_id, user.token)))
        except UnreadableReport as error:
            raise HTTPException(422, str(error)) from None
        store.save(patient_id, document_id, user.id, facts)
        log.info("drafts extracted patient=%s document=%s count=%d by=%s",
                 patient_id, document_id, len(facts), user.id)
        return {"found": len(facts)}

    @app.get("/api/patients/{patient_id}/drafts")
    def drafts(patient_id: Id, user: Clinician):
        files.documents(patient_id, user.token)  # raises unless consent is in place
        return store.list(patient_id)

    @app.post("/api/patients/{patient_id}/drafts/{draft_id}/status", status_code=204)
    def decide(patient_id: Id, draft_id: int, decision: Decision, user: Clinician):
        files.documents(patient_id, user.token)  # raises unless consent is in place
        if not store.set_status(patient_id, draft_id, decision.status):
            raise HTTPException(409)

    return app


def _env(name: str) -> str:
    """Environment first, then infra/.env."""
    if name in os.environ:
        return os.environ[name]
    env_file = Path(__file__).resolve().parents[3] / "infra" / ".env"
    for line in env_file.read_text().splitlines():
        key, _, value = line.partition("=")
        if key == name:
            return value
    raise RuntimeError(f"{name} is not set")


def build() -> FastAPI:
    issuer = "http://localhost:8081/realms/healthpnexus"
    database = f"host=localhost port=5433 dbname=drafts_db user=drafts_svc password={_env('DRAFTS_DB_PASSWORD')}"
    return create_app(ClinicianOnly(issuer, keycloak_keys(issuer)),
                      FileStorage("http://localhost:8092"), PostgresStore(database))
