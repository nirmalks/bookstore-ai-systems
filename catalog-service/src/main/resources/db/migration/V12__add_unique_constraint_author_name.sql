-- Flyway Migration: V12__add_unique_constraint_author_name.sql
-- Enforces uniqueness on author name to prevent duplicates during seeding

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'uq_author_name'
    ) THEN
        ALTER TABLE author ADD CONSTRAINT uq_author_name UNIQUE (name);
    END IF;
END $$;
