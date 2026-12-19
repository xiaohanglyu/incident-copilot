-- Investigation chat (spec 009): saved conversations with a model about one incident.
--
-- An incident has any number of sessions and at most one default session. A session's
-- messages are numbered from 1 with no gaps. Each send adds a pair: the user's message,
-- complete, and the assistant's reply, pending until the model answers or the deadline
-- passes. A session has at most one pending reply.

CREATE TABLE investigation_session (
    id          UUID        PRIMARY KEY DEFAULT uuidv7(),
    incident_id UUID        NOT NULL REFERENCES incident (id),
    is_default  BOOLEAN     NOT NULL,
    title       TEXT        NOT NULL,
    -- The model chosen for the session. It may later leave the registry; history stays.
    model_id    TEXT        NOT NULL,
    created_by  UUID        NOT NULL REFERENCES app_user (id),
    created_at  TIMESTAMPTZ NOT NULL,
    updated_at  TIMESTAMPTZ NOT NULL,
    version     BIGINT      NOT NULL,
    CONSTRAINT investigation_session_title_check CHECK (btrim(title) <> ''),
    CONSTRAINT investigation_session_model_id_check CHECK (btrim(model_id) <> ''),
    CONSTRAINT investigation_session_version_check CHECK (version >= 1)
);

-- At most one default session per incident; also the index for finding it.
CREATE UNIQUE INDEX investigation_session_incident_id_default_key
    ON investigation_session (incident_id) WHERE is_default;

CREATE INDEX investigation_session_incident_id_idx ON investigation_session (incident_id);

CREATE TABLE investigation_message (
    id         UUID        PRIMARY KEY DEFAULT uuidv7(),
    session_id UUID        NOT NULL REFERENCES investigation_session (id),
    sequence   BIGINT      NOT NULL,
    role       TEXT        NOT NULL,
    content    TEXT        NOT NULL,
    status     TEXT        NOT NULL,
    -- The model that answered; null for the user's own messages.
    model_id   TEXT,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    -- Also the index the message pages read, newest first.
    CONSTRAINT investigation_message_session_id_sequence_key UNIQUE (session_id, sequence),
    CONSTRAINT investigation_message_sequence_check CHECK (sequence >= 1),
    CONSTRAINT investigation_message_role_check CHECK (role IN ('USER', 'ASSISTANT')),
    CONSTRAINT investigation_message_status_check
        CHECK (status IN ('PENDING', 'COMPLETE', 'FAILED', 'INTERRUPTED')),
    -- A user's message is complete, nonblank, and names no model. A reply names its model.
    CONSTRAINT investigation_message_role_status_check CHECK (
        (role = 'USER' AND status = 'COMPLETE' AND model_id IS NULL AND btrim(content) <> '')
        OR (role = 'ASSISTANT' AND model_id IS NOT NULL AND btrim(model_id) <> ''))
);

-- At most one pending reply per session.
CREATE UNIQUE INDEX investigation_message_session_id_pending_key
    ON investigation_message (session_id) WHERE status = 'PENDING';
