"""Writes a tiny typed PDF with made-up lab results, for tests."""
import sys

SAMPLE = [
    "Sample Lab - made-up data",
    "Haemoglobin: 10.2 g/dL (13.0 - 17.0)",
    "Fasting Glucose 104 mg/dL 70-100",
    "Platelet Count 1,50,000 /cumm",
    "Collected on 12 May",
]


def make_pdf(lines: list[str]) -> bytes:
    text = "".join(f"1 0 0 1 50 {750 - 20 * i} Tm ({l.replace('(', chr(92) + '(').replace(')', chr(92) + ')')}) Tj\n"
                   for i, l in enumerate(lines))
    stream = f"BT /F1 12 Tf\n{text}ET".encode("latin-1")
    objects = [
        b"<< /Type /Catalog /Pages 2 0 R >>",
        b"<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
        b"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] /Contents 4 0 R "
        b"/Resources << /Font << /F1 5 0 R >> >> >>",
        b"<< /Length %d >>\nstream\n" % len(stream) + stream + b"\nendstream",
        b"<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>",
    ]
    out, offsets = bytearray(b"%PDF-1.4\n"), []
    for number, body in enumerate(objects, start=1):
        offsets.append(len(out))
        out += b"%d 0 obj\n" % number + body + b"\nendobj\n"
    xref = len(out)
    out += b"xref\n0 %d\n0000000000 65535 f \n" % (len(objects) + 1)
    out += b"".join(b"%010d 00000 n \n" % o for o in offsets)
    out += b"trailer\n<< /Size %d /Root 1 0 R >>\nstartxref\n%d\n%%%%EOF\n" % (len(objects) + 1, xref)
    return bytes(out)


if __name__ == "__main__":
    with open(sys.argv[1], "wb") as target:
        target.write(make_pdf(SAMPLE))
