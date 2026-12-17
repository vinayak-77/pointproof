-- F5: best card for a purchase. A merchant category cache and the spends a user records after paying.

-- One category per normalised merchant name. Filled from the curated dictionary today; later from the model (F6)
-- or by an admin. Never holds who searched for it.
CREATE TABLE merchant_category (
    merchant_norm  text        PRIMARY KEY CHECK (merchant_norm ~ '^[a-z0-9][a-z0-9-]*$'),
    category       text        NOT NULL,
    source         text        NOT NULL CHECK (source IN ('dictionary', 'llm', 'admin')),
    created_at     timestamptz NOT NULL DEFAULT now()
);

-- A purchase the user says they paid with one of their wallet cards ("I paid with this card"). Replayed through the
-- engine to know how much of each cap and milestone is used this period. No merchant text is kept, only its key.
CREATE TABLE spend (
    id              bigserial PRIMARY KEY,
    user_id         bigint        NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    wallet_card_id  bigint        NOT NULL REFERENCES wallet_card (id) ON DELETE CASCADE,
    amount          numeric(12,2) NOT NULL CHECK (amount > 0),
    category        text          NOT NULL,
    merchant_norm   text,
    channel         text          NOT NULL CHECK (channel IN ('online', 'offline', 'upi')),
    international   boolean       NOT NULL DEFAULT false,
    spent_on        date          NOT NULL,
    created_at      timestamptz   NOT NULL DEFAULT now()
);
CREATE INDEX spend_card_date ON spend (wallet_card_id, spent_on, id);
CREATE INDEX spend_user ON spend (user_id, spent_on DESC);
