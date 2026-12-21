CREATE TABLE accepted_project_documents (
    defense_id uuid NOT NULL,
    version integer NOT NULL,
    filename varchar(300) NOT NULL,
    sha256 varchar(64) NOT NULL,
    content bytea NOT NULL,
    PRIMARY KEY (defense_id, version),
    FOREIGN KEY (defense_id, version) REFERENCES conclusion_project_versions(defense_id, version)
);
