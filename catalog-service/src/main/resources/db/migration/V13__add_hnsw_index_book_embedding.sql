-- Flyway Migration: V13__add_hnsw_index_book_embedding.sql
-- Adds partial HNSW cosine index scoped to active nomic-embed-text embeddings

CREATE INDEX IF NOT EXISTS idx_book_embedding_hnsw
ON book_embedding USING hnsw (embedding vector_cosine_ops)
WHERE model_name = 'nomic-embed-text';
