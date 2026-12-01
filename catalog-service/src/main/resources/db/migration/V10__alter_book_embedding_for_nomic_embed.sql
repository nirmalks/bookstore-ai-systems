-- Flyway Migration: V10__alter_book_embedding_for_nomic_embed.sql
-- Adjust vector dimension from 1536 (OpenAI) to 768 (Ollama nomic-embed-text)

TRUNCATE TABLE book_embedding;

ALTER TABLE book_embedding 
    ALTER COLUMN embedding TYPE vector(768),
    ALTER COLUMN model_name SET DEFAULT 'nomic-embed-text';
