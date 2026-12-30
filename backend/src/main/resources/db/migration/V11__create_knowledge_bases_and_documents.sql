-- Knowledge bases and Markdown drafts (spec 016).
--
-- A project has any number of knowledge bases. A document belongs to one base of the same
-- project and has at most one draft, its working copy. Revisions are optimistic locks:
-- every change to a row matches the revision it was read at and raises it by one.
-- Deleting sets deleted_at and keeps the row.

CREATE TABLE knowledge_base (
    id          UUID          PRIMARY KEY DEFAULT uuidv7(),
    project_id  UUID          NOT NULL REFERENCES project (id),
    name        VARCHAR(100)  NOT NULL,
    description VARCHAR(2000),
    -- The AI Retrieval setting. It never affects what people can read.
    enabled     BOOLEAN       NOT NULL DEFAULT true,
    revision    BIGINT        NOT NULL,
    created_by  UUID          NOT NULL REFERENCES app_user (id),
    updated_by  UUID          NOT NULL REFERENCES app_user (id),
    created_at  TIMESTAMPTZ   NOT NULL,
    updated_at  TIMESTAMPTZ   NOT NULL,
    deleted_at  TIMESTAMPTZ,
    -- The target of project-scoped references.
    CONSTRAINT knowledge_base_project_id_id_key UNIQUE (project_id, id),
    CONSTRAINT knowledge_base_name_check CHECK (btrim(name) <> ''),
    CONSTRAINT knowledge_base_revision_check CHECK (revision >= 1)
);

-- A deleted base gives its name back.
CREATE UNIQUE INDEX knowledge_base_project_id_name_key
    ON knowledge_base (project_id, lower(name)) WHERE deleted_at IS NULL;

CREATE TABLE document (
    id                UUID        PRIMARY KEY DEFAULT uuidv7(),
    project_id        UUID        NOT NULL,
    knowledge_base_id UUID        NOT NULL,
    source            TEXT        NOT NULL,
    enabled           BOOLEAN     NOT NULL DEFAULT true,
    revision          BIGINT      NOT NULL,
    created_by        UUID        NOT NULL REFERENCES app_user (id),
    updated_by        UUID        NOT NULL REFERENCES app_user (id),
    created_at        TIMESTAMPTZ NOT NULL,
    updated_at        TIMESTAMPTZ NOT NULL,
    deleted_at        TIMESTAMPTZ,
    CONSTRAINT document_project_id_id_key UNIQUE (project_id, id),
    CONSTRAINT document_project_id_knowledge_base_id_fkey
        FOREIGN KEY (project_id, knowledge_base_id) REFERENCES knowledge_base (project_id, id),
    CONSTRAINT document_source_check CHECK (source IN ('MANUAL')),
    CONSTRAINT document_revision_check CHECK (revision >= 1)
);

CREATE INDEX document_project_id_knowledge_base_id_idx
    ON document (project_id, knowledge_base_id) WHERE deleted_at IS NULL;

-- Titles are unique within a base without regard to case. The base is on the document and
-- the title on the draft, so the application checks this while it holds the project's lock.
CREATE TABLE document_draft (
    document_id   UUID          PRIMARY KEY,
    project_id    UUID          NOT NULL,
    title         VARCHAR(200)  NOT NULL,
    description   VARCHAR(2000),
    document_type TEXT          NOT NULL,
    tags          TEXT[]        NOT NULL DEFAULT '{}',
    body          TEXT          NOT NULL,
    revision      BIGINT        NOT NULL,
    created_by    UUID          NOT NULL REFERENCES app_user (id),
    updated_by    UUID          NOT NULL REFERENCES app_user (id),
    created_at    TIMESTAMPTZ   NOT NULL,
    updated_at    TIMESTAMPTZ   NOT NULL,
    CONSTRAINT document_draft_project_id_document_id_fkey
        FOREIGN KEY (project_id, document_id) REFERENCES document (project_id, id),
    CONSTRAINT document_draft_title_check CHECK (btrim(title) <> ''),
    CONSTRAINT document_draft_document_type_check CHECK (document_type IN
        ('ARCHITECTURE', 'RUNBOOK', 'TROUBLESHOOTING', 'API_DOCUMENTATION', 'DEPLOYMENT', 'POSTMORTEM', 'GENERAL')),
    CONSTRAINT document_draft_tags_check CHECK (array_position(tags, NULL) IS NULL),
    CONSTRAINT document_draft_revision_check CHECK (revision >= 1)
);
