CREATE TABLE conclusion_project_versions (
    defense_id UUID NOT NULL REFERENCES defenses(id),
    version INTEGER NOT NULL CHECK (version > 0),
    snapshot_id UUID NOT NULL REFERENCES defense_extractions(id),
    body JSONB NOT NULL,
    PRIMARY KEY (defense_id, version)
);
