CREATE TABLE council_field_cards (
    defense_id uuid NOT NULL REFERENCES defenses(id),
    version integer NOT NULL CHECK (version > 0),
    snapshot_id uuid NOT NULL REFERENCES defense_extractions(id),
    card_json jsonb NOT NULL,
    PRIMARY KEY (defense_id, version)
);
