"""The terms.diff job (F9-S2): what changed on a card's page, labelled, sent to core-api.

core-api queues it when a source's new text is saved and an earlier version of the same source
has text. The job reads both texts from core-api, diffs them in code (diff.py), labels the
passages (classify.py) and posts them to /internal/term-changes, where an admin reviews them.
Posting the same document again stores nothing new, so a retried job is harmless.
"""

import logging
from typing import Any

from app.changes.classify import ChangeClassifier
from app.changes.diff import diff

log = logging.getLogger(__name__)


class DiffHandler:
    def __init__(self, core: Any, classifier: ChangeClassifier) -> None:
        self._core = core
        self._classifier = classifier

    async def __call__(self, job: dict[str, Any]) -> dict[str, Any]:
        payload = job["payload"]
        new_id = int(payload["source_document_id"])
        old_id = int(payload["previous_document_id"])
        old = await self._core.document_text(old_id)
        new = await self._core.document_text(new_id)
        passages = diff(old, new)
        labelled, model = await self._classifier.label(passages, job["id"])
        result = await self._core.post_term_changes(
            {
                "job_id": job["id"],
                "source_document_id": new_id,
                "previous_document_id": old_id,
                "model": model,
                "changes": [p.body() for p in labelled],
            }
        )
        types = sorted({p.change_type for p in labelled})
        log.info("terms.diff %s -> %s: %d passages %s", old_id, new_id, len(labelled), types)
        return {
            "passages": len(labelled),
            "stored": (result or {}).get("stored", 0),
            "types": types,
        }
