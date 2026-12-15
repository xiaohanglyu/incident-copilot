-- Access management: account status, roles, projects, and role assignments.
--
-- Existing users stay as they are, now ACTIVE with session version 0 and no roles.
-- A role is GLOBAL or PROJECT. Each assignment table carries the scope it accepts and
-- references roles by (code, scope), so the database itself refuses a project role in
-- user_roles or a global role in project_user_roles.

ALTER TABLE users
    ADD COLUMN status          TEXT        NOT NULL DEFAULT 'ACTIVE',
    ADD COLUMN disabled_at     TIMESTAMPTZ,
    ADD COLUMN disabled_by     UUID        REFERENCES users (id),
    ADD COLUMN session_version BIGINT      NOT NULL DEFAULT 0,
    ADD CONSTRAINT users_status_check CHECK (status IN ('ACTIVE', 'DISABLED')),
    -- Who disabled an account and when are recorded together and cleared together.
    ADD CONSTRAINT users_disabled_fields_check CHECK (
        (status = 'ACTIVE' AND disabled_at IS NULL AND disabled_by IS NULL)
        OR (status = 'DISABLED' AND disabled_at IS NOT NULL AND disabled_by IS NOT NULL));

CREATE TABLE roles (
    code  TEXT PRIMARY KEY,
    scope TEXT NOT NULL CHECK (scope IN ('GLOBAL', 'PROJECT')),
    CONSTRAINT roles_code_scope_key UNIQUE (code, scope)
);

INSERT INTO roles (code, scope) VALUES
    ('ADMIN', 'GLOBAL'),
    ('PROJECT_OWNER', 'PROJECT'),
    ('ON_CALL_ENGINEER', 'PROJECT'),
    ('STAKEHOLDER', 'PROJECT');

-- Global role assignments.
CREATE TABLE user_roles (
    user_id    UUID NOT NULL REFERENCES users (id),
    role_code  TEXT NOT NULL,
    role_scope TEXT NOT NULL DEFAULT 'GLOBAL' CHECK (role_scope = 'GLOBAL'),
    PRIMARY KEY (user_id, role_code),
    FOREIGN KEY (role_code, role_scope) REFERENCES roles (code, scope)
);

CREATE TABLE projects (
    id          UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    name        VARCHAR(100) NOT NULL CHECK (btrim(name) <> ''),
    description TEXT,
    status      TEXT         NOT NULL CHECK (status IN ('ACTIVE', 'DISABLED')),
    created_by  UUID         NOT NULL REFERENCES users (id),
    created_at  TIMESTAMPTZ  NOT NULL,
    updated_at  TIMESTAMPTZ  NOT NULL,
    CONSTRAINT projects_name_key UNIQUE (name)
);

-- Project role assignments. A user is a member of a project while they hold at least
-- one role in it.
CREATE TABLE project_user_roles (
    project_id UUID NOT NULL REFERENCES projects (id),
    user_id    UUID NOT NULL REFERENCES users (id),
    role_code  TEXT NOT NULL,
    role_scope TEXT NOT NULL DEFAULT 'PROJECT' CHECK (role_scope = 'PROJECT'),
    PRIMARY KEY (project_id, user_id, role_code),
    FOREIGN KEY (role_code, role_scope) REFERENCES roles (code, scope)
);

CREATE INDEX project_user_roles_user_id_idx ON project_user_roles (user_id);

-- One-time system steps, such as granting the first admin. A row means it is done for good.
CREATE TABLE system_initializations (
    name         TEXT        PRIMARY KEY,
    completed_at TIMESTAMPTZ NOT NULL
);
