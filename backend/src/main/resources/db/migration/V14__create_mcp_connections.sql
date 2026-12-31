-- MCP connections (spec 015): a project's own settings and credentials for an MCP server.
--
-- A connection stays pinned to the template version it was configured from. Later versions,
-- and disabling or deleting the template, leave it as it is until someone upgrades it.

CREATE TABLE mcp_connection (
    id                     UUID          PRIMARY KEY DEFAULT uuidv7(),
    project_id             UUID          NOT NULL REFERENCES project (id),
    template_version_id    UUID          NOT NULL REFERENCES mcp_template_version (id),
    name                   VARCHAR(100)  NOT NULL,
    description            TEXT,
    url                    VARCHAR(2048) NOT NULL,
    api_key_header_name    VARCHAR(100),
    -- An ordered array of {name, value, isSecret}. A secret value is in encrypted_credentials.
    headers                JSONB         NOT NULL,
    -- Every secret of the connection, encrypted by the application. Null once deleted.
    encrypted_credentials  BYTEA,
    -- Raised when a setting that a test depends on changes.
    configuration_revision BIGINT        NOT NULL,
    enabled                BOOLEAN       NOT NULL,
    tested_revision        BIGINT,
    test_result            TEXT          NOT NULL,
    test_failure_reason    TEXT,
    tested_at              TIMESTAMPTZ,
    version                BIGINT        NOT NULL,
    created_by             UUID          NOT NULL REFERENCES app_user (id),
    updated_by             UUID          NOT NULL REFERENCES app_user (id),
    created_at             TIMESTAMPTZ   NOT NULL,
    updated_at             TIMESTAMPTZ   NOT NULL,
    deleted_at             TIMESTAMPTZ,
    CONSTRAINT mcp_connection_name_check CHECK (btrim(name) <> ''),
    CONSTRAINT mcp_connection_description_check CHECK (btrim(description) <> ''),
    CONSTRAINT mcp_connection_url_check CHECK (btrim(url) <> ''),
    CONSTRAINT mcp_connection_headers_check CHECK (
        jsonb_typeof(headers) = 'array'
        AND NOT jsonb_path_exists(headers, '$[*] ? (@.isSecret == true && @.value != null)')),
    CONSTRAINT mcp_connection_configuration_revision_check CHECK (configuration_revision >= 1),
    CONSTRAINT mcp_connection_version_check CHECK (version >= 1),
    CONSTRAINT mcp_connection_test_result_check CHECK (test_result IN ('UNTESTED', 'SUCCESS', 'FAILED')),
    -- A stored result always belongs to the current settings.
    CONSTRAINT mcp_connection_tested_revision_check CHECK (
        CASE WHEN test_result = 'UNTESTED' THEN tested_revision IS NULL AND tested_at IS NULL
             ELSE tested_revision IS NOT NULL AND tested_revision = configuration_revision AND tested_at IS NOT NULL
        END),
    CONSTRAINT mcp_connection_test_failure_reason_check
        CHECK ((test_result = 'FAILED') = (test_failure_reason IS NOT NULL)),
    -- A deleted connection is disabled and keeps no secret.
    CONSTRAINT mcp_connection_deleted_at_check CHECK (
        CASE WHEN deleted_at IS NULL THEN encrypted_credentials IS NOT NULL
             ELSE encrypted_credentials IS NULL AND NOT enabled
        END)
);

-- Names are unique in a project without regard to case, and free again after deletion.
CREATE UNIQUE INDEX mcp_connection_project_id_name_key ON mcp_connection (project_id, lower(name))
    WHERE deleted_at IS NULL;
