import time

import httpx
import jwt
import pytest
from cryptography.hazmat.primitives.asymmetric import rsa
from fastapi.testclient import TestClient

from app.auth import ClinicianOnly
from app.extract import parse_lines
from app.files import FileStorage
from app.main import create_app
from tests.pdf_sample import SAMPLE, make_pdf

ISSUER = "http://issuer.test"
KEY = rsa.generate_private_key(public_exponent=65537, key_size=2048)
URL = "/api/patients/1/documents/5/drafts"


class MemoryStore:
    def __init__(self):
        self.rows = []

    def save(self, patient_id, document_id, user_id, facts):
        self.rows += facts

    def list(self, patient_id):
        return [{"test": f.test} for f in self.rows]


def token(role="clinician", key=KEY, expires=300):
    claims = {"iss": ISSUER, "sub": "u1", "exp": int(time.time()) + expires, "realm_access": {"roles": [role]}}
    return {"Authorization": "Bearer " + jwt.encode(claims, key, algorithm="RS256")}


def client(consent=True, status="current", kind="application/pdf", content=None, store=None):
    def handler(request):
        if not consent:
            return httpx.Response(403)
        if request.url.path.endswith("/content"):
            return httpx.Response(200, content=content or make_pdf(SAMPLE))
        return httpx.Response(200, json=[{"id": "5", "status": status, "contentType": kind}])

    files = FileStorage("http://files.test", httpx.MockTransport(handler))
    verify = ClinicianOnly(ISSUER, lambda _: KEY.public_key())
    return TestClient(create_app(verify, files, store or MemoryStore()))


def test_reads_lab_lines_from_a_pdf():
    store = MemoryStore()
    response = client(store=store).post(URL, headers=token())
    assert response.status_code == 201
    assert response.json() == {"found": 3}
    first, _, platelets = store.rows
    assert (first.test, first.value, first.unit) == ("Haemoglobin", "10.2", "g/dL")
    assert (first.reference_low, first.reference_high) == ("13.0", "17.0")
    assert platelets.value == "150000"


@pytest.mark.parametrize("line", [
    "Collected on 12 May", "Age: 45 years", "Phone 9876543210", "TSH < 0.01 mIU/L",
    "Glucose 104 mg/dL repeat advised", "Page 1 of 2",
])
def test_ignores_lines_it_cannot_read_fully(line):
    assert parse_lines(line) == []


def test_keeps_digits_in_test_names():
    fact = parse_lines("Vitamin B12: 350 pg/mL")[0]
    assert (fact.test, fact.value) == ("Vitamin B12", "350")


def test_without_consent_nothing_is_read_or_stored():
    store = MemoryStore()
    api = client(consent=False, store=store)
    assert api.post(URL, headers=token()).status_code == 403
    assert api.get("/api/patients/1/drafts", headers=token()).status_code == 403
    assert store.rows == []


def test_rejects_missing_forged_expired_and_wrong_role():
    api = client()
    other = rsa.generate_private_key(public_exponent=65537, key_size=2048)
    assert api.post(URL).status_code == 401
    assert api.post(URL, headers=token(key=other)).status_code == 401
    assert api.post(URL, headers=token(expires=-10)).status_code == 401
    assert api.post(URL, headers=token(role="patient")).status_code == 403


@pytest.mark.parametrize("options,expected", [
    ({"status": "superseded"}, 409),
    ({"kind": "image/png"}, 415),
    ({"content": b"%PDF-1.4 broken"}, 422),
])
def test_refuses_documents_it_should_not_read(options, expected):
    assert client(**options).post(URL, headers=token()).status_code == expected


class DecidingStore(MemoryStore):
    def set_status(self, patient_id, draft_id, status):
        return draft_id == 1


@pytest.mark.parametrize("consent,draft,status,expected", [
    (True, 1, "approved", 204),
    (True, 2, "approved", 409),
    (True, 1, "anything", 422),
    (False, 1, "approved", 403),
])
def test_recording_a_decision(consent, draft, status, expected):
    api = client(consent=consent, store=DecidingStore())
    response = api.post(f"/api/patients/1/drafts/{draft}/status", json={"status": status}, headers=token())
    assert response.status_code == expected
