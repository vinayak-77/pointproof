-- F10: points a user holds on a wallet card and when they expire, one row per lot (a bank statement often lists
-- several expiry dates). Only the user enters these; nothing is read from the bank. A daily job reminds 60, 30 and
-- 7 days before each lot expires, once per lot and threshold (notification dedupe key expiry:{lot}:{days}).
CREATE TABLE points_lot (
    id              bigserial   PRIMARY KEY,
    user_id         bigint      NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    wallet_card_id  bigint      NOT NULL REFERENCES wallet_card (id) ON DELETE CASCADE,
    points          bigint      NOT NULL CHECK (points > 0 AND points <= 100000000),
    expires_on      date        NOT NULL,
    created_at      timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX points_lot_card ON points_lot (wallet_card_id, expires_on, id);
CREATE INDEX points_lot_due ON points_lot (expires_on);
