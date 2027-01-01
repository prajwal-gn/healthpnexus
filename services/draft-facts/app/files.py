"""Reads documents through File Storage, which enforces the patient's consent."""
import httpx
from fastapi import HTTPException


class FileStorage:
    def __init__(self, base_url: str, transport: httpx.BaseTransport | None = None):
        self.client = httpx.Client(base_url=base_url, transport=transport, timeout=20)

    def documents(self, patient_id: str, token: str) -> list[dict]:
        return self._get(f"/api/patients/{patient_id}/documents", token).json()

    def content(self, patient_id: str, document_id: str, token: str) -> bytes:
        return self._get(f"/api/patients/{patient_id}/documents/{document_id}/content", token).content

    def _get(self, path: str, token: str) -> httpx.Response:
        try:
            response = self.client.get(path, headers={"Authorization": f"Bearer {token}"})
        except httpx.HTTPError:
            raise HTTPException(503, "File Storage is unavailable") from None
        if response.status_code in (403, 404):
            raise HTTPException(response.status_code)
        if response.status_code != 200:
            raise HTTPException(502, "File Storage request failed")
        return response
