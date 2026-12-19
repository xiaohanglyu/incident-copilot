-- Local users, one per external identity.
--
-- An identity is the exact (issuer, subject) pair from a validated ID token. Email is
-- profile data only: it is neither unique nor used to match accounts.

CREATE TABLE users (
    id            UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    issuer        TEXT         NOT NULL CHECK (btrim(issuer) <> ''),
    subject       TEXT         NOT NULL CHECK (btrim(subject) <> ''),
    display_name  VARCHAR(255),
    email         VARCHAR(320),
    created_at    TIMESTAMPTZ  NOT NULL,
    updated_at    TIMESTAMPTZ  NOT NULL,
    last_login_at TIMESTAMPTZ  NOT NULL,
    CONSTRAINT users_issuer_subject_key UNIQUE (issuer, subject)
);
