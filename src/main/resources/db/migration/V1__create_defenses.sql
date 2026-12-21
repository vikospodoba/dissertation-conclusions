CREATE TABLE defenses (
    id UUID PRIMARY KEY,
    council_code TEXT NOT NULL CHECK (btrim(council_code) <> ''),
    applicant_name TEXT NOT NULL CHECK (btrim(applicant_name) <> ''),
    degree TEXT NOT NULL CHECK (degree IN ('CANDIDATE', 'DOCTOR')),
    scheduled_date DATE NOT NULL
);
