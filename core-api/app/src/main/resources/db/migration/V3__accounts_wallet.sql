-- F3: accounts, sign-in, wallet and account deletion. No passwords and no card numbers are stored anywhere.

CREATE TABLE app_user (
    id               bigserial PRIMARY KEY,
    email            text        NOT NULL,
    created_at       timestamptz NOT NULL DEFAULT now(),
    last_sign_in_at  timestamptz,
    deleted_at       timestamptz,
    CONSTRAINT app_user_email_lower CHECK (email = lower(email))
);
CREATE UNIQUE INDEX app_user_email ON app_user (email);
CREATE INDEX app_user_deleted ON app_user (deleted_at) WHERE deleted_at IS NOT NULL;

-- One-time sign-in codes: only an HMAC of the code is kept.
CREATE TABLE email_code (
    id          bigserial PRIMARY KEY,
    email       text        NOT NULL,
    code_hash   text        NOT NULL,
    expires_at  timestamptz NOT NULL,
    attempts    int         NOT NULL DEFAULT 0,
    used_at     timestamptz,
    created_at  timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX email_code_latest ON email_code (email, created_at DESC);

-- Refresh tokens: only a SHA-256 of the token is kept. Rotation keeps one family per sign-in.
CREATE TABLE refresh_token (
    id           bigserial PRIMARY KEY,
    user_id      bigint      NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    family_id    uuid        NOT NULL,
    token_hash   text        NOT NULL UNIQUE,
    created_at   timestamptz NOT NULL DEFAULT now(),
    expires_at   timestamptz NOT NULL,
    used_at      timestamptz,
    revoked_at   timestamptz
);
CREATE INDEX refresh_token_family ON refresh_token (family_id);
CREATE INDEX refresh_token_user ON refresh_token (user_id);

CREATE TABLE wallet_card (
    id                    bigserial PRIMARY KEY,
    user_id               bigint      NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    card_id               bigint      NOT NULL REFERENCES card (id),
    nickname              text,
    statement_day         smallint    CHECK (statement_day BETWEEN 1 AND 31),
    anniversary_month     smallint    CHECK (anniversary_month BETWEEN 1 AND 12),
    anniversary_year      smallint    CHECK (anniversary_year BETWEEN 1990 AND 2100),
    preferred_redemption  text,
    created_at            timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT wallet_card_once UNIQUE (user_id, card_id),
    CONSTRAINT wallet_card_nickname_length CHECK (char_length(nickname) <= 40)
);

-- What the daily purge removed, without the email: the account id, when deletion was asked and done, and row counts.
CREATE TABLE account_deletion_log (
    id             bigserial PRIMARY KEY,
    user_id        bigint      NOT NULL,
    requested_at   timestamptz NOT NULL,
    purged_at      timestamptz NOT NULL DEFAULT now(),
    rows_deleted   jsonb       NOT NULL
);
