-- MCP templates (spec 015): global definitions of the settings a project supplies for an
-- MCP server.
--
-- A template's settings live in versions numbered from 1. Saving an edit appends a version
-- and never changes an earlier one. Enabling, disabling and deleting append nothing.
-- V10 and V11 are left out on purpose: they are reserved for other features.

CREATE TABLE mcp_template (
    id         UUID         PRIMARY KEY DEFAULT uuidv7(),
    name       VARCHAR(100) NOT NULL,
    enabled    BOOLEAN      NOT NULL,
    created_at TIMESTAMPTZ  NOT NULL,
    updated_at TIMESTAMPTZ  NOT NULL,
    -- Set once. A deleted template keeps its versions.
    deleted_at TIMESTAMPTZ,
    CONSTRAINT mcp_template_name_check CHECK (btrim(name) <> '')
);

-- Names are unique without regard to case, and free again once the template is deleted.
CREATE UNIQUE INDEX mcp_template_name_key ON mcp_template (lower(name)) WHERE deleted_at IS NULL;

CREATE TABLE mcp_template_version (
    id                  UUID          PRIMARY KEY DEFAULT uuidv7(),
    template_id         UUID          NOT NULL REFERENCES mcp_template (id),
    version_number      BIGINT        NOT NULL,
    description         TEXT,
    transport           TEXT          NOT NULL,
    default_url         VARCHAR(2048),
    authentication_type TEXT          NOT NULL,
    -- An ordered array of {name, defaultValue, isSecret}.
    headers             JSONB         NOT NULL,
    -- Null for a version this migration seeds.
    created_by          UUID          REFERENCES app_user (id),
    created_at          TIMESTAMPTZ   NOT NULL,
    -- Also the index that finds a template's latest version.
    CONSTRAINT mcp_template_version_template_id_version_number_key UNIQUE (template_id, version_number),
    CONSTRAINT mcp_template_version_version_number_check CHECK (version_number >= 1),
    CONSTRAINT mcp_template_version_description_check CHECK (btrim(description) <> ''),
    CONSTRAINT mcp_template_version_transport_check CHECK (transport = 'STREAMABLE_HTTP'),
    CONSTRAINT mcp_template_version_default_url_check CHECK (btrim(default_url) <> ''),
    CONSTRAINT mcp_template_version_authentication_type_check
        CHECK (authentication_type IN ('NONE', 'BEARER_TOKEN', 'API_KEY', 'BASIC')),
    -- A secret header never has a default: a template holds no secrets.
    CONSTRAINT mcp_template_version_headers_check CHECK (
        jsonb_typeof(headers) = 'array'
        AND NOT jsonb_path_exists(headers, '$[*] ? (@.isSecret == true && @.defaultValue != null)'))
);

-- Versions are immutable: the database refuses to change or remove one.
CREATE FUNCTION mcp_template_version_reject_change() RETURNS trigger
    LANGUAGE plpgsql AS
$$
BEGIN
    RAISE EXCEPTION 'mcp_template_version is append-only';
END;
$$;

CREATE TRIGGER mcp_template_version_append_only
    BEFORE UPDATE OR DELETE ON mcp_template_version
    FOR EACH ROW EXECUTE FUNCTION mcp_template_version_reject_change();

-- GitHub's hosted server, limited to read-only tools. From here on it is an ordinary
-- template: an admin may edit, disable or delete it, and nothing seeds it again.
WITH github AS (
    INSERT INTO mcp_template (name, enabled, created_at, updated_at)
    VALUES ('GitHub', TRUE, now(), now())
    RETURNING id
)
INSERT INTO mcp_template_version (template_id, version_number, description, transport, default_url,
                                  authentication_type, headers, created_by, created_at)
SELECT id, 1, 'Read-only access to GitHub through its hosted MCP server.', 'STREAMABLE_HTTP',
       'https://api.githubcopilot.com/mcp/readonly', 'BEARER_TOKEN', '[]', NULL, now()
FROM github;
