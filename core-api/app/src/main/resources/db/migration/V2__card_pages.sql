-- F4: public card pages and "Report a problem".

-- "Last checked" on a card page is when the latest refresh finished, whether or not anything changed.
ALTER TABLE refresh ADD COLUMN finished_at timestamptz;
UPDATE refresh SET finished_at = requested_at WHERE status IN ('unchanged', 'done', 'failed');

-- A visitor's report on a published rule becomes a review item (F4-S2).
ALTER TABLE review_item ADD COLUMN created_at timestamptz NOT NULL DEFAULT now();
ALTER TABLE review_item DROP CONSTRAINT review_item_issue_check;
ALTER TABLE review_item ADD CONSTRAINT review_item_issue_check
    CHECK (issue IN ('new_rule', 'quote_mismatch', 'missing_quote', 'low_confidence', 'changed', 'user_report'));
CREATE INDEX review_item_open_reports ON review_item (created_at DESC) WHERE issue = 'user_report' AND status = 'open';

ALTER TABLE review_event DROP CONSTRAINT review_event_action_check;
ALTER TABLE review_event ADD CONSTRAINT review_event_action_check
    CHECK (action IN ('approve_item', 'reject_item', 'edit_rules', 'reject_draft', 'publish', 'resolve_report'));
