ALTER TABLE defense_extractions ADD COLUMN operation_id UUID;
CREATE UNIQUE INDEX defense_extraction_operation ON defense_extractions(defense_id, operation_id) WHERE operation_id IS NOT NULL;
CREATE TABLE extraction_jobs (
    id UUID PRIMARY KEY,
    defense_id UUID NOT NULL REFERENCES defenses(id),
    request_key UUID NOT NULL,
    request_hash TEXT NOT NULL,
    expected_snapshot_id UUID,
    state TEXT NOT NULL,
    attempts INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    started_at TIMESTAMPTZ,
    finished_at TIMESTAMPTZ,
    result_snapshot_id UUID REFERENCES defense_extractions(id),
    error TEXT NOT NULL DEFAULT '',
    inputs_json BYTEA NOT NULL,
    UNIQUE(defense_id, request_key)
);
CREATE INDEX extraction_jobs_queue ON extraction_jobs(created_at) WHERE state = 'QUEUED';
