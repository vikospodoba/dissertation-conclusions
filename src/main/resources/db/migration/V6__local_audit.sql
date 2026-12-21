CREATE TABLE local_audit (
    id UUID PRIMARY KEY,
    defense_id UUID NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    action TEXT NOT NULL,
    actor TEXT NOT NULL,
    resource TEXT NOT NULL
);
CREATE INDEX local_audit_defense ON local_audit(defense_id, created_at);
