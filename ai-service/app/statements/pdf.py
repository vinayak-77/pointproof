"""Opens a statement PDF (with its password, if any) and returns the text of each page."""

import io

import pdfplumber
from pdfminer.pdfdocument import PDFPasswordIncorrect

from app.statements import errors
from app.statements.errors import StatementProblem

MAX_PAGES = 30


def page_texts(pdf: bytes, password: str | None) -> list[str]:
    try:
        doc = pdfplumber.open(io.BytesIO(pdf), password=password or "")
    except Exception as e:  # pdfplumber wraps pdfminer's errors
        if _is_password_error(e):
            raise StatementProblem(
                errors.WRONG_PASSWORD if password else errors.NEEDS_PASSWORD
            ) from None
        raise StatementProblem(errors.NOT_A_PDF) from None
    with doc:
        try:
            pages = doc.pages
        except Exception as e:  # noqa: BLE001 - encrypted files can fail here instead
            if _is_password_error(e):
                raise StatementProblem(
                    errors.WRONG_PASSWORD if password else errors.NEEDS_PASSWORD
                ) from None
            raise StatementProblem(errors.NOT_A_PDF) from None
        if len(pages) > MAX_PAGES:
            raise StatementProblem(errors.TOO_MANY_PAGES)
        texts = [(p.extract_text() or "") for p in pages]
    if not any(t.strip() for t in texts):
        raise StatementProblem(errors.NO_TEXT)
    return texts


def _is_password_error(e: BaseException) -> bool:
    seen: BaseException | None = e
    while seen is not None:
        if isinstance(seen, PDFPasswordIncorrect) or any(
            isinstance(a, PDFPasswordIncorrect) for a in getattr(seen, "args", ())
        ):
            return True
        seen = seen.__cause__ or seen.__context__
    return False
