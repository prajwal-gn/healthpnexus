"""Draft facts live in their own database, never in the FHIR record."""
from dataclasses import asdict

import psycopg
from psycopg.rows import dict_row

from .extract import Fact

SCHEMA = """
CREATE TABLE IF NOT EXISTS draft_fact (
    id             BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    patient_id     TEXT NOT NULL,
    document_id    TEXT NOT NULL,
    test           TEXT NOT NULL,
    value          TEXT NOT NULL,
    unit           TEXT NOT NULL,
    reference_low  TEXT,
    reference_high TEXT,
    line_number    INTEGER NOT NULL,
    source_line    TEXT NOT NULL,
    status         TEXT NOT NULL DEFAULT 'draft',
    created_by     TEXT NOT NULL,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (document_id, line_number)
)
"""


class PostgresStore:
    def __init__(self, conninfo: str):
        self.conninfo = conninfo
        with self._connect() as db:
            db.execute(SCHEMA)

    def _connect(self):
        return psycopg.connect(self.conninfo, row_factory=dict_row)

    def save(self, patient_id: str, document_id: str, user_id: str, facts: list[Fact]) -> None:
        """Running extraction twice on a document does not create duplicates."""
        with self._connect() as db:
            for fact in facts:
                db.execute(
                    """INSERT INTO draft_fact (patient_id, document_id, test, value, unit, reference_low,
                           reference_high, line_number, source_line, created_by)
                       VALUES (%(patient)s, %(document)s, %(test)s, %(value)s, %(unit)s, %(reference_low)s,
                           %(reference_high)s, %(line_number)s, %(source_line)s, %(user)s)
                       ON CONFLICT (document_id, line_number) DO NOTHING""",
                    asdict(fact) | {"patient": patient_id, "document": document_id, "user": user_id})

    def set_status(self, patient_id: str, draft_id: int, status: str) -> bool:
        """A decided draft cannot be decided differently."""
        with self._connect() as db:
            done = db.execute(
                """UPDATE draft_fact SET status = %(status)s
                   WHERE id = %(id)s AND patient_id = %(patient)s AND status IN ('draft', %(status)s)""",
                {"status": status, "id": draft_id, "patient": patient_id})
            return done.rowcount == 1

    def list(self, patient_id: str) -> list[dict]:
        with self._connect() as db:
            return db.execute(
                """SELECT id, document_id, test, value, unit, reference_low, reference_high,
                          line_number, source_line, status
                   FROM draft_fact WHERE patient_id = %s ORDER BY document_id, line_number""",
                (patient_id,)).fetchall()
