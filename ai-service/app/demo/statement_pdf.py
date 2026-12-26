"""A Demo Bank statement as a real PDF, written with the standard library only.

The demo needs statements dated in the last few months, whenever it is run, so they are made at
seed time. One page, one built-in font, plain ASCII text: just enough PDF for the F7 parser.
"""

from collections.abc import Sequence
from datetime import date

Row = tuple[date, str, str]


def _day(d: date) -> str:
    return d.strftime("%d %b %Y")


def statement_lines(start: date, end: date, rows: Sequence[Row]) -> list[str]:
    """The fictional layout app/statements/layouts/demo_bank.py reads. The name, address, phone and
    UPI id are made up; they are here so the masking can be shown."""
    return [
        "DEMO BANK",
        "Credit Card Statement",
        "Name: ASHA VERMA",
        "Address: Flat 4B, Lakeview Towers",
        "Indiranagar, Bengaluru 560038",
        "Card number: XXXX XXXX XXXX 4321",
        f"Statement period: {_day(start)} to {_day(end)}",
        "Date Description Amount (Rs)",
        *(f"{_day(d)} {text} {amount}" for d, text, amount in rows),
    ]


def _escape(text: str) -> str:
    return text.replace("\\", r"\\").replace("(", r"\(").replace(")", r"\)")


def make_pdf(lines: Sequence[str]) -> bytes:
    text = "\n".join(f"({_escape(ln)}) Tj T*" for ln in lines)
    stream = f"BT /F1 10 Tf 14 TL 50 790 Td\n{text}\nET".encode("ascii")
    objects = [
        b"<< /Type /Catalog /Pages 2 0 R >>",
        b"<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
        b"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Contents 4 0 R"
        b" /Resources << /Font << /F1 5 0 R >> >> >>",
        b"<< /Length %d >>\nstream\n%s\nendstream" % (len(stream), stream),
        b"<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>",
    ]
    out = bytearray(b"%PDF-1.4\n")
    offsets = []
    for number, body in enumerate(objects, 1):
        offsets.append(len(out))
        out += b"%d 0 obj\n%s\nendobj\n" % (number, body)
    xref = len(out)
    out += b"xref\n0 %d\n0000000000 65535 f \n" % (len(objects) + 1)
    out += b"".join(b"%010d 00000 n \n" % o for o in offsets)
    out += b"trailer\n<< /Size %d /Root 1 0 R >>\nstartxref\n%d\n%%%%EOF\n" % (
        len(objects) + 1,
        xref,
    )
    return bytes(out)
