CREATE TABLE template_series (code varchar(80) PRIMARY KEY, version integer NOT NULL CHECK (version >= 0));
CREATE UNIQUE INDEX conclusion_template_series_versions
    ON conclusion_templates ((metadata->>'code'), ((metadata->>'version')::integer))
    WHERE metadata->>'code' IS NOT NULL AND metadata->>'code' <> '';
CREATE TABLE check_registry_series (code varchar(80) PRIMARY KEY, version integer NOT NULL CHECK (version >= 0));
CREATE TABLE check_registry_versions (
    id uuid PRIMARY KEY,
    code varchar(80) NOT NULL REFERENCES check_registry_series(code),
    version integer NOT NULL CHECK (version > 0),
    body jsonb NOT NULL,
    UNIQUE (code, version)
);
