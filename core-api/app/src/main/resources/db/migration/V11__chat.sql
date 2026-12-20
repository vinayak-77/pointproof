-- F6 chat assistant: conversations, their messages, and the card terms split into passages for search.

CREATE TABLE chat_conversation (
    id         bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id    bigint      NOT NULL REFERENCES app_user (id),
    title      text        NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX chat_conversation_user ON chat_conversation (user_id, updated_at DESC);

-- citations: [{n, key, card, quote, url, fetched_at}] as the AI service resolved them from this turn's tool results.
-- outcome: grounded (first answer passed the number check), regenerated (second try passed), template (built from
-- tool output after two failures), declined (out of scope), limited (round or token limit hit), error.
CREATE TABLE chat_message (
    id              bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    conversation_id bigint      NOT NULL REFERENCES chat_conversation (id) ON DELETE CASCADE,
    role            text        NOT NULL CHECK (role IN ('user', 'assistant')),
    text            text        NOT NULL,
    citations       jsonb       NOT NULL DEFAULT '[]',
    outcome         text        CHECK (outcome IN ('grounded', 'regenerated', 'template', 'declined', 'limited',
                                                   'error')),
    created_at      timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX chat_message_conversation ON chat_message (conversation_id, id);

-- Passages of the latest normalised text of each card source, for search_terms (Postgres full-text search).
CREATE TABLE term_chunk (
    id                 bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    card_id            bigint  NOT NULL REFERENCES card (id),
    source_document_id bigint  NOT NULL REFERENCES source_document (id),
    position           int     NOT NULL,
    section            text,
    text               text    NOT NULL,
    search             tsvector GENERATED ALWAYS AS
                           (to_tsvector('english', coalesce(section, '') || ' ' || text)) STORED
);
CREATE INDEX term_chunk_search ON term_chunk USING gin (search);
CREATE INDEX term_chunk_document ON term_chunk (source_document_id);
