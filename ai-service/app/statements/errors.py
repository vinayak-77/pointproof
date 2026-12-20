"""Failures the user can act on. The message is shown to them as it is (core-api D9)."""

from app.errors import PermanentError


class StatementProblem(PermanentError):
    """A statement that cannot be read for a reason the user can fix or understand."""


WRONG_PASSWORD = "The PDF password is wrong. Upload the statement again with the right password."
NEEDS_PASSWORD = (
    "This PDF is locked. Upload it again with its password (often in the bank's email)."
)
PASSWORD_EXPIRED = (
    "The password was kept for an hour only. Upload the statement again with its password."
)
TOO_MANY_PAGES = "PointProof reads statements of up to 30 pages."
NO_TEXT = (
    "This PDF has no text to read (it may be a scan). Download the statement again from your bank."
)
NOT_A_PDF = "This file could not be opened as a PDF."
UNSUPPORTED = "PointProof cannot read this bank's statement layout yet."
NO_TRANSACTIONS = "No transactions were found in this statement."
FILE_EXPIRED = "The uploaded file was kept for a day only. Upload the statement again."
