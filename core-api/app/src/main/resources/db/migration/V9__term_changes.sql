-- F9: changed passages between two versions of a card's terms document, their type, and their link to the
-- published version that took them in. The model only labels a passage; it never decides a reward.

ALTER TABLE job DROP CONSTRAINT job_type_check;
ALTER TABLE job ADD CONSTRAINT job_type_check
    CHECK (type IN ('terms.fetch', 'terms.extract', 'statement.parse', 'terms.diff'));

CREATE TABLE term_change (
    id                    bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    card_id               bigint      NOT NULL REFERENCES card (id),
    source_document_id    bigint      NOT NULL REFERENCES source_document (id),
    previous_document_id  bigint      NOT NULL REFERENCES source_document (id),
    job_id                bigint      REFERENCES job (id),
    ord                   int         NOT NULL CHECK (ord >= 1),
    section               text,
    old_text              text,
    new_text              text,
    change_type           text        NOT NULL
                          CHECK (change_type IN ('earn_rate', 'cap', 'exclusion', 'fee', 'milestone', 'redemption',
                                                 'cosmetic', 'unclassified')),
    summary               text,
    model                 text,
    status                text        NOT NULL DEFAULT 'open' CHECK (status IN ('open', 'closed', 'published')),
    closed_by             text,
    rule_set_id           bigint      REFERENCES rule_set (id),
    created_at            timestamptz NOT NULL DEFAULT now(),
    UNIQUE (source_document_id, ord),
    CHECK (old_text IS NOT NULL OR new_text IS NOT NULL)
);
CREATE INDEX term_change_card ON term_change (card_id, status, created_at);
CREATE INDEX term_change_rule_set ON term_change (rule_set_id);

-- F9-S1: one nightly radar run per date, whichever instance gets there first.
CREATE TABLE radar_run (
    run_date    date        PRIMARY KEY,
    started_at  timestamptz NOT NULL DEFAULT now(),
    refreshes   int         NOT NULL DEFAULT 0
);

-- F9-S3: what a published change costs each holder, kept for the notification and for the history page's count.
CREATE TABLE change_impact (
    id              bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    rule_set_id     bigint        NOT NULL REFERENCES rule_set (id),
    previous_id     bigint        NOT NULL REFERENCES rule_set (id),
    user_id         bigint        NOT NULL REFERENCES app_user (id),
    wallet_card_id  bigint        NOT NULL,
    profile_source  text          NOT NULL CHECK (profile_source IN ('spends', 'questionnaire')),
    before_net      numeric(12,2) NOT NULL,
    after_net       numeric(12,2) NOT NULL,
    yearly_change   numeric(12,2) NOT NULL,
    notified        boolean       NOT NULL DEFAULT false,
    created_at      timestamptz   NOT NULL DEFAULT now(),
    UNIQUE (rule_set_id, wallet_card_id)
);
