CREATE TABLE defense_extractions (
    id UUID PRIMARY KEY,
    defense_id UUID NOT NULL REFERENCES defenses(id),
    version INTEGER NOT NULL CHECK (version > 0),
    created_at TIMESTAMPTZ NOT NULL,
    schema_version TEXT NOT NULL,
    card_json JSONB NOT NULL,
    UNIQUE (defense_id, version)
);

CREATE TABLE extraction_originals (
    extraction_id UUID NOT NULL REFERENCES defense_extractions(id),
    document_id TEXT NOT NULL,
    filename TEXT NOT NULL,
    content BYTEA NOT NULL,
    ocr_json JSONB,
    PRIMARY KEY (extraction_id, document_id)
);
