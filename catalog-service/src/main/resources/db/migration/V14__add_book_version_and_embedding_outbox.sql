-- Flyway Migration: V14__add_book_version_and_embedding_outbox.sql
-- Adds optimistic/stale-event versioning to book and book_embedding,
-- and creates the transactional outbox table for async Kafka embedding ingestion.

ALTER TABLE book
    ADD COLUMN IF NOT EXISTS version BIGINT NOT NULL DEFAULT 0;

ALTER TABLE book_embedding
    ADD COLUMN IF NOT EXISTS book_version BIGINT NOT NULL DEFAULT 0;

CREATE TABLE book_embedding_outbox (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    event_id VARCHAR(36) NOT NULL,
    book_id BIGINT NOT NULL,
    book_version BIGINT NOT NULL,
    action VARCHAR(20) NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    retry_count INT NOT NULL DEFAULT 0,
    next_retry_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    claim_expires_at TIMESTAMP WITH TIME ZONE,
    last_error TEXT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    published_at TIMESTAMP WITH TIME ZONE,
    CONSTRAINT uq_book_embedding_outbox_event_id UNIQUE (event_id)
);

CREATE INDEX idx_book_embedding_outbox_poll
    ON book_embedding_outbox (status, next_retry_at, claim_expires_at);
