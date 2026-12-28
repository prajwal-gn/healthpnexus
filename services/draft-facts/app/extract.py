"""Simple rules that pick lab results out of a typed PDF. No AI model is used."""
import io
import re
from dataclasses import dataclass

from pypdf import PdfReader

MAX_PAGES = 20

UNITS = [
    "g/dL", "mg/dL", "µg/dL", "ug/dL", "g/L", "mg/L", "mmol/L", "µmol/L", "umol/L", "mEq/L",
    "U/L", "IU/L", "IU/mL", "mIU/L", "mIU/mL", "µIU/mL", "uIU/mL", "ng/mL", "ng/dL", "pg/mL",
    "%", "fL", "pg", "mm/hr", "cells/µL", "cells/uL", "cells/cumm", "/µL", "/uL", "/cumm",
    "million/µL", "million/uL", "million/cumm", "lakhs/cumm", "lakh/cumm",
]
_NUMBER = r"\d+(?:,\d{2,3})*(?:\.\d+)?"
_UNIT = "|".join(re.escape(u) for u in sorted(UNITS, key=len, reverse=True))

# The whole line must match, so nothing on it is silently ignored.
LINE = re.compile(
    rf"^\s*(?P<test>[A-Za-z][A-Za-z0-9 ()/,.'-]*?)(?:\s*:\s*|\s+)"
    rf"(?P<value>{_NUMBER})\s*(?P<unit>(?i:{_UNIT}))"
    rf"(?:\s+[HL])?"
    rf"(?:\s*[\(\[]?\s*(?P<low>{_NUMBER})\s*[-–]\s*(?P<high>{_NUMBER})\s*(?:(?i:{_UNIT}))?\s*[\)\]]?)?\s*$"
)


class UnreadableReport(Exception):
    pass


@dataclass(frozen=True)
class Fact:
    test: str
    value: str
    unit: str
    reference_low: str | None
    reference_high: str | None
    line_number: int
    source_line: str


def parse_lines(text: str) -> list[Fact]:
    facts = []
    for number, line in enumerate(text.splitlines(), start=1):
        match = LINE.match(line)
        if not match:
            continue
        plain = lambda v: v.replace(",", "") if v else None
        facts.append(Fact(
            test=match["test"].strip(), value=plain(match["value"]), unit=match["unit"],
            reference_low=plain(match["low"]), reference_high=plain(match["high"]),
            line_number=number, source_line=line.strip()))
    return facts


def pdf_text(content: bytes) -> str:
    try:
        pages = PdfReader(io.BytesIO(content)).pages
        if len(pages) > MAX_PAGES:
            raise UnreadableReport(f"More than {MAX_PAGES} pages")
        text = "\n".join(page.extract_text() or "" for page in pages)
    except UnreadableReport:
        raise
    except Exception as error:  # a damaged or hostile PDF must not crash the service
        raise UnreadableReport("The PDF could not be read") from error
    if not text.strip():
        raise UnreadableReport("No text found. Scanned reports are not supported yet")
    return text
