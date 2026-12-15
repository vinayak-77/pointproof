-- F2 card knowledge pipeline: cards and their sources, fetched documents, versioned rule sets,
-- review queue, golden examples, jobs with a transactional outbox, and the LLM call log.
-- Status columns are text with CHECK constraints so the allowed values are visible in the schema (F2 D14).

CREATE TABLE card (
    id          bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    slug        text        NOT NULL UNIQUE CHECK (slug ~ '^[a-z0-9][a-z0-9-]*$'),
    issuer      text        NOT NULL,
    name        text        NOT NULL,
    network     text        NOT NULL,
    variant     text,
    status      text        NOT NULL DEFAULT 'active' CHECK (status IN ('active', 'discontinued')),
    created_at  timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE card_source (
    id          bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    card_id     bigint      NOT NULL REFERENCES card (id),
    url         text        NOT NULL,
    kind_hint   text        CHECK (kind_hint IN ('html', 'pdf')),
    added_at    timestamptz NOT NULL DEFAULT now(),
    removed_at  timestamptz,
    UNIQUE (card_id, url)
);

CREATE TABLE source_document (
    id              bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    card_id         bigint      NOT NULL REFERENCES card (id),
    card_source_id  bigint      NOT NULL REFERENCES card_source (id),
    url             text        NOT NULL,
    kind            text        NOT NULL CHECK (kind IN ('html', 'pdf')),
    sha256          char(64)    NOT NULL,
    object_key      text        NOT NULL,
    fetched_at      timestamptz NOT NULL DEFAULT now(),
    normalised_text text,
    normalised_at   timestamptz
);
CREATE INDEX source_document_latest ON source_document (card_source_id, fetched_at DESC, id DESC);

CREATE TABLE refresh (
    id            bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    card_id       bigint      NOT NULL REFERENCES card (id),
    requested_by  text        NOT NULL,
    requested_at  timestamptz NOT NULL DEFAULT now(),
    status        text        NOT NULL DEFAULT 'fetching'
                  CHECK (status IN ('fetching', 'extracting', 'unchanged', 'done', 'failed')),
    extract_job_id bigint
);
CREATE INDEX refresh_card ON refresh (card_id, requested_at DESC);

CREATE TABLE job (
    id               bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    type             text        NOT NULL CHECK (type IN ('terms.fetch', 'terms.extract')),
    idempotency_key  text        NOT NULL UNIQUE,
    status           text        NOT NULL DEFAULT 'queued'
                     CHECK (status IN ('queued', 'running', 'retry_wait', 'succeeded', 'failed')),
    attempts         int         NOT NULL DEFAULT 0,
    next_run_at      timestamptz,
    payload          jsonb       NOT NULL,
    result           jsonb,
    error            text,
    refresh_id       bigint      REFERENCES refresh (id),
    created_at       timestamptz NOT NULL DEFAULT now(),
    updated_at       timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX job_refresh ON job (refresh_id);
CREATE INDEX job_retry_due ON job (next_run_at) WHERE status = 'retry_wait';
ALTER TABLE refresh ADD CONSTRAINT refresh_extract_job FOREIGN KEY (extract_job_id) REFERENCES job (id);

CREATE TABLE outbox (
    id            bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    job_id        bigint      NOT NULL REFERENCES job (id),
    stream        text        NOT NULL,
    published_at  timestamptz,
    created_at    timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX outbox_unpublished ON outbox (id) WHERE published_at IS NULL;

CREATE TABLE rule_set (
    id                 bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    card_id            bigint      NOT NULL REFERENCES card (id),
    version            int         NOT NULL CHECK (version >= 1),
    status             text        NOT NULL
                       CHECK (status IN ('draft', 'in_review', 'published', 'superseded', 'rejected', 'rejected_by_validation')),
    rules              jsonb       NOT NULL,
    schema_version     int         NOT NULL,
    created_from_job   bigint      REFERENCES job (id),
    validation_errors  jsonb,
    not_stated         jsonb,
    model              text,
    prompt_version     text,
    created_at         timestamptz NOT NULL DEFAULT now(),
    published_at       timestamptz,
    published_by       text,
    UNIQUE (card_id, version)
);
-- At most one published version per card, even under concurrent publishes.
CREATE UNIQUE INDEX rule_set_one_published ON rule_set (card_id) WHERE status = 'published';

CREATE TABLE rule_source (
    id                  bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    rule_set_id         bigint NOT NULL REFERENCES rule_set (id),
    rule_key            text   NOT NULL,
    source_document_id  bigint REFERENCES source_document (id),
    quote               text   NOT NULL,
    char_start          int,
    char_end            int,
    CHECK ((source_document_id IS NULL) = (char_start IS NULL) AND (char_start IS NULL) = (char_end IS NULL))
);
CREATE INDEX rule_source_rule_set ON rule_source (rule_set_id);

CREATE TABLE review_item (
    id           bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    rule_set_id  bigint      NOT NULL REFERENCES rule_set (id),
    rule_key     text        NOT NULL,
    issue        text        NOT NULL
                 CHECK (issue IN ('new_rule', 'quote_mismatch', 'missing_quote', 'low_confidence', 'changed')),
    detail       text,
    status       text        NOT NULL DEFAULT 'open' CHECK (status IN ('open', 'approved', 'rejected')),
    reviewer     text,
    decided_at   timestamptz
);
CREATE INDEX review_item_rule_set ON review_item (rule_set_id);

CREATE TABLE review_event (
    id              bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    rule_set_id     bigint      NOT NULL REFERENCES rule_set (id),
    action          text        NOT NULL
                    CHECK (action IN ('approve_item', 'reject_item', 'edit_rules', 'reject_draft', 'publish')),
    review_item_id  bigint      REFERENCES review_item (id),
    reviewer        text        NOT NULL,
    before          jsonb,
    after           jsonb,
    note            text,
    at              timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX review_event_rule_set ON review_event (rule_set_id);

CREATE TABLE golden_example (
    id              bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    card_id         bigint      NOT NULL REFERENCES card (id),
    name            text        NOT NULL,
    purchase        jsonb       NOT NULL,
    state           jsonb,
    expected_units  bigint      NOT NULL CHECK (expected_units >= 0),
    source_note     text        NOT NULL,
    created_by      text        NOT NULL,
    created_at      timestamptz NOT NULL DEFAULT now(),
    UNIQUE (card_id, name)
);

CREATE TABLE llm_call (
    id                 bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    job_id             bigint      REFERENCES job (id),
    purpose            text        NOT NULL,
    model              text        NOT NULL,
    input_tokens       int         NOT NULL DEFAULT 0,
    output_tokens      int         NOT NULL DEFAULT 0,
    cache_read_tokens  int         NOT NULL DEFAULT 0,
    cost_usd_micros    bigint      NOT NULL DEFAULT 0 CHECK (cost_usd_micros >= 0),
    latency_ms         int         NOT NULL DEFAULT 0,
    cache_hit          boolean     NOT NULL DEFAULT false,
    stop_reason        text,
    created_at         timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX llm_call_purpose ON llm_call (purpose, created_at);
