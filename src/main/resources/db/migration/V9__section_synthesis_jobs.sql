CREATE TABLE section_synthesis_jobs (
    id UUID PRIMARY KEY,
    defense_id UUID NOT NULL REFERENCES defenses(id) ON DELETE CASCADE,
    request_key UUID NOT NULL,
    request_hash VARCHAR(64) NOT NULL,
    section_id VARCHAR(100) NOT NULL,
    expected_version INTEGER NOT NULL,
    state VARCHAR(30) NOT NULL DEFAULT 'QUEUED',
    attempts INTEGER NOT NULL DEFAULT 0,
    actor VARCHAR(200) NOT NULL,
    reason VARCHAR(2000) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    started_at TIMESTAMPTZ,
    finished_at TIMESTAMPTZ,
    result_version INTEGER,
    error VARCHAR(2000) NOT NULL DEFAULT '',
    input_json BYTEA NOT NULL,
    draft_json BYTEA,
    UNIQUE (defense_id, request_key)
);
CREATE INDEX section_synthesis_jobs_queue ON section_synthesis_jobs(created_at) WHERE state = 'QUEUED';
