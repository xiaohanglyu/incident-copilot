-- Keep verified investigation links together, even when an attempt is rejected.
ALTER TABLE incident ADD CONSTRAINT incident_project_id_id_key UNIQUE (project_id, id);
ALTER TABLE investigation_session ADD CONSTRAINT investigation_session_incident_id_id_key UNIQUE (incident_id, id);

CREATE TABLE tool_execution (
    id UUID PRIMARY KEY DEFAULT uuidv7(),
    request_id UUID NOT NULL UNIQUE,
    executed_by UUID NOT NULL REFERENCES app_user (id),
    project_id UUID,
    incident_id UUID,
    session_id UUID,
    tool_name TEXT,
    started_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    status TEXT NOT NULL,
    duration_ms BIGINT CHECK (duration_ms >= 0),
    error_code TEXT,
    FOREIGN KEY (project_id, incident_id) REFERENCES incident (project_id, id) MATCH FULL,
    FOREIGN KEY (incident_id, session_id) REFERENCES investigation_session (incident_id, id) MATCH FULL,
    CHECK (status = 'FAILED' OR (session_id IS NOT NULL AND tool_name IS NOT NULL)),
    CHECK (tool_name IS NULL OR tool_name ~ '^[a-z][a-z0-9_]{0,63}$'),
    CHECK (
        (status = 'RUNNING' AND duration_ms IS NULL AND error_code IS NULL)
        OR (status = 'SUCCEEDED' AND duration_ms IS NOT NULL AND error_code IS NULL)
        OR (status IN ('FAILED', 'TIMED_OUT') AND duration_ms IS NOT NULL AND error_code IS NOT NULL)
    )
);

CREATE INDEX tool_execution_executed_by_idx ON tool_execution (executed_by);
CREATE INDEX tool_execution_project_id_incident_id_idx ON tool_execution (project_id, incident_id);
CREATE INDEX tool_execution_incident_id_session_id_idx ON tool_execution (incident_id, session_id);
