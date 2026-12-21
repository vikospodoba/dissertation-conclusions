CREATE TABLE transcript_comparisons (
    id UUID PRIMARY KEY,
    defense_id UUID NOT NULL,
    project_version INTEGER NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    report JSONB NOT NULL,
    source_text TEXT NOT NULL,
    FOREIGN KEY (defense_id, project_version) REFERENCES conclusion_project_versions(defense_id, version)
);
