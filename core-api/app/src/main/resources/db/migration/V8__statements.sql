-- F7: uploaded statements, their masked transactions, and where spends came from.
CREATE TABLE statement (
    id               bigserial PRIMARY KEY,
    user_id          bigint      NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    wallet_card_id   bigint      NOT NULL REFERENCES wallet_card (id) ON DELETE CASCADE,
    file_sha256      text        NOT NULL,
    file_bytes       integer     NOT NULL CHECK (file_bytes > 0),
    status           text        NOT NULL CHECK (status IN ('parsing', 'ready', 'failed')),
    job_id           bigint      REFERENCES job (id),
    layout           text,
    needs_check      boolean     NOT NULL DEFAULT false,
    period_start     date,
    period_end       date,
    error            text,
    file_deleted_at  timestamptz,
    parsed_at        timestamptz,
    created_at       timestamptz NOT NULL DEFAULT now(),
    UNIQUE (user_id, file_sha256)
);
CREATE INDEX statement_user ON statement (user_id, created_at DESC);

ALTER TABLE spend ADD COLUMN source text NOT NULL DEFAULT 'manual' CHECK (source IN ('manual', 'statement'));

-- Descriptions are masked before they leave the AI service: no card numbers, names, phones, emails or addresses.
CREATE TABLE statement_txn (
    id               bigserial PRIMARY KEY,
    statement_id     bigint        NOT NULL REFERENCES statement (id) ON DELETE CASCADE,
    line             integer       NOT NULL,
    txn_date         date          NOT NULL,
    description      text          NOT NULL,
    merchant_norm    text,
    amount           numeric(12,2) NOT NULL CHECK (amount > 0),
    kind             text          NOT NULL CHECK (kind IN ('debit', 'credit')),
    category         text,
    category_source  text          NOT NULL CHECK (category_source IN ('dictionary', 'admin', 'llm', 'unknown', 'user')),
    international    boolean       NOT NULL DEFAULT false,
    spend_id         bigint        REFERENCES spend (id) ON DELETE SET NULL,
    UNIQUE (statement_id, line)
);

-- A user's category correction, for an admin to accept into the shared merchant cache (F7-S4).
CREATE TABLE merchant_suggestion (
    id             bigserial PRIMARY KEY,
    merchant_norm  text        NOT NULL,
    category       text        NOT NULL,
    user_id        bigint      REFERENCES app_user (id) ON DELETE SET NULL,
    status         text        NOT NULL DEFAULT 'open' CHECK (status IN ('open', 'accepted', 'rejected')),
    created_at     timestamptz NOT NULL DEFAULT now(),
    UNIQUE (merchant_norm, category, user_id)
);

ALTER TABLE job DROP CONSTRAINT job_type_check;
ALTER TABLE job ADD CONSTRAINT job_type_check CHECK (type IN ('terms.fetch', 'terms.extract', 'statement.parse'));
