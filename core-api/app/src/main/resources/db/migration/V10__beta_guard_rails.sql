-- R1: invite-only beta, and feedback from every page.

-- Who may sign in while pointproof.beta.invite-only is on. Addresses are stored normalised (trimmed, lower case).
CREATE TABLE invite (
    email       text        PRIMARY KEY CHECK (char_length(email) <= 254),
    invited_by  text        NOT NULL CHECK (char_length(invited_by) <= 100),
    note        text        CHECK (char_length(note) <= 200),
    created_at  timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE feedback (
    id          bigserial   PRIMARY KEY,
    user_id     bigint      REFERENCES app_user (id) ON DELETE SET NULL,
    page        text        NOT NULL CHECK (page ~ '^/' AND char_length(page) <= 200),
    message     text        NOT NULL CHECK (char_length(message) BETWEEN 1 AND 2000),
    status      text        NOT NULL DEFAULT 'open' CHECK (status IN ('open', 'closed')),
    closed_by   text,
    created_at  timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX feedback_open ON feedback (status, created_at DESC);
