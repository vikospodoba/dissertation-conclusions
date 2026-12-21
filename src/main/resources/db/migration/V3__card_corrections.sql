CREATE TABLE extraction_card_revisions (
    extraction_id UUID NOT NULL REFERENCES defense_extractions(id),
    revision INTEGER NOT NULL CHECK (revision > 0),
    created_at TIMESTAMPTZ NOT NULL,
    actor TEXT NOT NULL,
    comment TEXT NOT NULL,
    values_json JSONB NOT NULL,
    changes_json JSONB NOT NULL,
    PRIMARY KEY (extraction_id, revision)
);
