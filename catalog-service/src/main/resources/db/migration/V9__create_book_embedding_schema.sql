-- Flyway Migration: V9__create_book_embedding_schema.sql

-- 1. Enable vector extension (idempotent)
CREATE EXTENSION IF NOT EXISTS vector;

-- 2. Create normalized book_embedding table with 1536 dimensions
CREATE TABLE book_embedding (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    book_id BIGINT NOT NULL,
    chunk_index INT NOT NULL DEFAULT 0,
    chunk_content TEXT NOT NULL,
    embedding vector(1536) NOT NULL,
    model_name VARCHAR(100) NOT NULL DEFAULT 'text-embedding-3-small',
    created_at TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP NOT NULL,
    CONSTRAINT fk_book_embedding_book FOREIGN KEY (book_id) REFERENCES Book (id) ON DELETE CASCADE,
    CONSTRAINT uq_book_model_chunk UNIQUE (book_id, model_name, chunk_index)
);

-- Index for model-scoped lookups
CREATE INDEX idx_book_embedding_model ON book_embedding (model_name);
