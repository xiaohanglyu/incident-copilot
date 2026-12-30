-- Publications of documents (spec 016).
--
-- A version is an immutable copy of a draft. A document points to the version readers see,
-- and may have a draft beside it. Rolling back adds a version, so numbers never go back.

CREATE TABLE document_version (
    id             UUID          PRIMARY KEY DEFAULT uuidv7(),
    project_id     UUID          NOT NULL,
    document_id    UUID          NOT NULL,
    version_number BIGINT        NOT NULL,
    title          VARCHAR(200)  NOT NULL,
    description    VARCHAR(2000),
    document_type  TEXT          NOT NULL,
    tags           TEXT[]        NOT NULL DEFAULT '{}',
    body           TEXT          NOT NULL,
    -- Where the document's draft revisions stood at publication. The next draft continues
    -- from here, so an editor opened on an older draft can never match a newer one.
    draft_revision BIGINT        NOT NULL,
    published_by   UUID          NOT NULL REFERENCES app_user (id),
    published_at   TIMESTAMPTZ   NOT NULL,
    CONSTRAINT document_version_document_id_version_number_key UNIQUE (document_id, version_number),
    -- The target of a document's reference to its current version.
    CONSTRAINT document_version_project_id_document_id_id_key UNIQUE (project_id, document_id, id),
    CONSTRAINT document_version_project_id_document_id_fkey
        FOREIGN KEY (project_id, document_id) REFERENCES document (project_id, id),
    CONSTRAINT document_version_version_number_check CHECK (version_number >= 1),
    CONSTRAINT document_version_title_check CHECK (btrim(title) <> ''),
    CONSTRAINT document_version_document_type_check CHECK (document_type IN
        ('ARCHITECTURE', 'RUNBOOK', 'TROUBLESHOOTING', 'API_DOCUMENTATION', 'DEPLOYMENT', 'POSTMORTEM', 'GENERAL')),
    CONSTRAINT document_version_tags_check CHECK (array_position(tags, NULL) IS NULL),
    CONSTRAINT document_version_draft_revision_check CHECK (draft_revision >= 1)
);

CREATE FUNCTION document_version_reject_change() RETURNS trigger
    LANGUAGE plpgsql AS
$$
BEGIN
    RAISE EXCEPTION 'document_version is append-only';
END;
$$;

CREATE TRIGGER document_version_append_only
    BEFORE UPDATE OR DELETE ON document_version
    FOR EACH ROW EXECUTE FUNCTION document_version_reject_change();

-- Null until the document is first published.
ALTER TABLE document
    ADD COLUMN current_version_id UUID,
    ADD CONSTRAINT document_current_version_id_fkey
        FOREIGN KEY (project_id, id, current_version_id) REFERENCES document_version (project_id, document_id, id);
