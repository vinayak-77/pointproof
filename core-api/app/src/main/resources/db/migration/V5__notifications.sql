-- F8: the in-app notification inbox, the one alert channel at launch (devaluations, expiry, milestones, renewal
-- verdicts, statements). A dedupe key per user means a scheduled job that runs twice can never alert twice.
CREATE TABLE notification (
    id          bigserial PRIMARY KEY,
    user_id     bigint      NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    type        text        NOT NULL
                CHECK (type IN ('DEVALUATION', 'EXPIRY', 'MILESTONE', 'RENEWAL_VERDICT', 'STATEMENT_READY')),
    title       text        NOT NULL CHECK (char_length(title) <= 120),
    body        text        NOT NULL CHECK (char_length(body) <= 1000),
    link        text        CHECK (link ~ '^/[^/\\]'),
    dedupe_key  text        NOT NULL CHECK (char_length(dedupe_key) <= 200),
    created_at  timestamptz NOT NULL DEFAULT now(),
    read_at     timestamptz,
    CONSTRAINT notification_once UNIQUE (user_id, dedupe_key)
);
CREATE INDEX notification_inbox ON notification (user_id, created_at DESC, id DESC);
CREATE INDEX notification_unread ON notification (user_id) WHERE read_at IS NULL;
