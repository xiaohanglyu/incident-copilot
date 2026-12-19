-- Incident management (spec 008): incidents and their append-only event history.
--
-- An incident stays in the project it was reported in. Its creator is its investigator.
-- Every change raises the incident's version by one and appends exactly one event with
-- that version, in the same transaction, so the history has one event per version.

CREATE TABLE incident (
    id                 UUID        PRIMARY KEY DEFAULT uuidv7(),
    -- INC-XXXX-XXXX-XXXX: the lowest 60 bits of id in Crockford Base32.
    incident_number    TEXT        NOT NULL,
    project_id         UUID        NOT NULL REFERENCES project (id),
    title              TEXT        NOT NULL,
    description        TEXT        NOT NULL,
    severity           TEXT        NOT NULL,
    status             TEXT        NOT NULL,
    affected_services  TEXT[]      NOT NULL DEFAULT '{}',
    symptoms           TEXT,
    occurred_at        TIMESTAMPTZ,
    additional_context TEXT,
    created_by         UUID        NOT NULL REFERENCES app_user (id),
    investigator_id    UUID        NOT NULL REFERENCES app_user (id),
    created_at         TIMESTAMPTZ NOT NULL,
    updated_at         TIMESTAMPTZ NOT NULL,
    version            BIGINT      NOT NULL,
    CONSTRAINT incident_incident_number_key UNIQUE (incident_number),
    CONSTRAINT incident_incident_number_check
        CHECK (incident_number ~ '^INC-[0-9A-HJKMNP-TV-Z]{4}-[0-9A-HJKMNP-TV-Z]{4}-[0-9A-HJKMNP-TV-Z]{4}$'),
    CONSTRAINT incident_title_check CHECK (btrim(title) <> ''),
    CONSTRAINT incident_description_check CHECK (btrim(description) <> ''),
    CONSTRAINT incident_severity_check CHECK (severity IN ('SEV1', 'SEV2', 'SEV3', 'SEV4')),
    CONSTRAINT incident_status_check CHECK (status IN ('OPEN', 'INVESTIGATING', 'RESOLVED', 'CLOSED')),
    CONSTRAINT incident_affected_services_check CHECK (array_position(affected_services, NULL) IS NULL),
    CONSTRAINT incident_version_check CHECK (version >= 1)
);

-- The incident list: one project, newest first, id as the tie-breaker.
CREATE INDEX incident_project_id_created_at_idx ON incident (project_id, created_at DESC, id);

CREATE TABLE incident_event (
    id              UUID        PRIMARY KEY DEFAULT uuidv7(),
    incident_id     UUID        NOT NULL REFERENCES incident (id),
    version         BIGINT      NOT NULL,
    event_type      TEXT        NOT NULL,
    actor_id        UUID        NOT NULL REFERENCES app_user (id),
    previous_status TEXT,
    new_status      TEXT,
    reason          TEXT,
    created_at      TIMESTAMPTZ NOT NULL,
    -- Also the index the timeline reads, in version order.
    CONSTRAINT incident_event_incident_id_version_key UNIQUE (incident_id, version),
    CONSTRAINT incident_event_version_check CHECK (version >= 1),
    CONSTRAINT incident_event_status_check CHECK (
        (previous_status IS NULL OR previous_status IN ('OPEN', 'INVESTIGATING', 'RESOLVED', 'CLOSED'))
        AND (new_status IS NULL OR new_status IN ('OPEN', 'INVESTIGATING', 'RESOLVED', 'CLOSED'))),
    CONSTRAINT incident_event_reason_check CHECK (reason IS NULL OR btrim(reason) <> ''),
    -- Each event type records exactly the fields it describes.
    CONSTRAINT incident_event_event_type_check CHECK (
        (event_type = 'CREATED' AND version = 1 AND previous_status IS NULL AND new_status = 'OPEN'
            AND reason IS NULL)
        OR (event_type = 'DETAILS_UPDATED' AND previous_status IS NULL AND new_status IS NULL AND reason IS NULL)
        OR (event_type = 'STATUS_CHANGED' AND previous_status IS NOT NULL AND new_status IS NOT NULL
            AND previous_status <> new_status))
);

-- Events are immutable: the database refuses to change or remove one.
CREATE FUNCTION incident_event_reject_change() RETURNS trigger
    LANGUAGE plpgsql AS
$$
BEGIN
    RAISE EXCEPTION 'incident_event is append-only';
END;
$$;

CREATE TRIGGER incident_event_append_only
    BEFORE UPDATE OR DELETE ON incident_event
    FOR EACH ROW EXECUTE FUNCTION incident_event_reject_change();
