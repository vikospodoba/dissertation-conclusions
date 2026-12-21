ALTER TABLE extraction_jobs
    ADD COLUMN retained_document_ids jsonb NOT NULL DEFAULT '[]'::jsonb;
