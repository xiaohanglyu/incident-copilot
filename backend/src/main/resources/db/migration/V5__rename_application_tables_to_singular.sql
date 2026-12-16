-- Singular table names, as docs/database.md asks: users becomes app_user, and so on.
-- Constraints and indexes take the new table prefix too, the generated names included.
--
-- Only names change. Rows, keys, defaults and the rules the constraints enforce stay as
-- they are, and so do the column names and flyway_schema_history. Flyway runs this file
-- in one transaction: if a table is missing or a new name is taken, every rename is
-- rolled back and startup stops. Stop any backend that still uses the old names first.

-- Tables. Foreign keys follow the tables they point at on their own.

ALTER TABLE users RENAME TO app_user;
ALTER TABLE projects RENAME TO project;
ALTER TABLE roles RENAME TO role;
ALTER TABLE user_roles RENAME TO user_role;
ALTER TABLE project_user_roles RENAME TO project_user_role;
ALTER TABLE system_initializations RENAME TO system_initialization;

-- Constraints. Renaming a primary key or unique constraint renames its index as well.

ALTER TABLE app_user RENAME CONSTRAINT users_pkey TO app_user_pkey;
ALTER TABLE app_user RENAME CONSTRAINT users_issuer_subject_key TO app_user_issuer_subject_key;
ALTER TABLE app_user RENAME CONSTRAINT users_disabled_by_fkey TO app_user_disabled_by_fkey;
ALTER TABLE app_user RENAME CONSTRAINT users_issuer_check TO app_user_issuer_check;
ALTER TABLE app_user RENAME CONSTRAINT users_subject_check TO app_user_subject_check;
ALTER TABLE app_user RENAME CONSTRAINT users_status_check TO app_user_status_check;
ALTER TABLE app_user RENAME CONSTRAINT users_disabled_fields_check TO app_user_disabled_fields_check;
ALTER TABLE app_user RENAME CONSTRAINT users_id_not_null TO app_user_id_not_null;
ALTER TABLE app_user RENAME CONSTRAINT users_issuer_not_null TO app_user_issuer_not_null;
ALTER TABLE app_user RENAME CONSTRAINT users_subject_not_null TO app_user_subject_not_null;
ALTER TABLE app_user RENAME CONSTRAINT users_created_at_not_null TO app_user_created_at_not_null;
ALTER TABLE app_user RENAME CONSTRAINT users_updated_at_not_null TO app_user_updated_at_not_null;
ALTER TABLE app_user RENAME CONSTRAINT users_last_login_at_not_null TO app_user_last_login_at_not_null;
ALTER TABLE app_user RENAME CONSTRAINT users_status_not_null TO app_user_status_not_null;
ALTER TABLE app_user RENAME CONSTRAINT users_session_version_not_null TO app_user_session_version_not_null;

ALTER TABLE project RENAME CONSTRAINT projects_pkey TO project_pkey;
ALTER TABLE project RENAME CONSTRAINT projects_name_key TO project_name_key;
ALTER TABLE project RENAME CONSTRAINT projects_created_by_fkey TO project_created_by_fkey;
ALTER TABLE project RENAME CONSTRAINT projects_name_check TO project_name_check;
ALTER TABLE project RENAME CONSTRAINT projects_status_check TO project_status_check;
ALTER TABLE project RENAME CONSTRAINT projects_id_not_null TO project_id_not_null;
ALTER TABLE project RENAME CONSTRAINT projects_name_not_null TO project_name_not_null;
ALTER TABLE project RENAME CONSTRAINT projects_status_not_null TO project_status_not_null;
ALTER TABLE project RENAME CONSTRAINT projects_created_by_not_null TO project_created_by_not_null;
ALTER TABLE project RENAME CONSTRAINT projects_created_at_not_null TO project_created_at_not_null;
ALTER TABLE project RENAME CONSTRAINT projects_updated_at_not_null TO project_updated_at_not_null;

ALTER TABLE role RENAME CONSTRAINT roles_pkey TO role_pkey;
ALTER TABLE role RENAME CONSTRAINT roles_code_scope_key TO role_code_scope_key;
ALTER TABLE role RENAME CONSTRAINT roles_scope_check TO role_scope_check;
ALTER TABLE role RENAME CONSTRAINT roles_code_not_null TO role_code_not_null;
ALTER TABLE role RENAME CONSTRAINT roles_scope_not_null TO role_scope_not_null;

ALTER TABLE user_role RENAME CONSTRAINT user_roles_pkey TO user_role_pkey;
ALTER TABLE user_role RENAME CONSTRAINT user_roles_user_id_fkey TO user_role_user_id_fkey;
ALTER TABLE user_role RENAME CONSTRAINT user_roles_role_code_role_scope_fkey TO user_role_role_code_role_scope_fkey;
ALTER TABLE user_role RENAME CONSTRAINT user_roles_role_scope_check TO user_role_role_scope_check;
ALTER TABLE user_role RENAME CONSTRAINT user_roles_user_id_not_null TO user_role_user_id_not_null;
ALTER TABLE user_role RENAME CONSTRAINT user_roles_role_code_not_null TO user_role_role_code_not_null;
ALTER TABLE user_role RENAME CONSTRAINT user_roles_role_scope_not_null TO user_role_role_scope_not_null;

ALTER TABLE project_user_role RENAME CONSTRAINT project_user_roles_pkey TO project_user_role_pkey;
ALTER TABLE project_user_role RENAME CONSTRAINT project_user_roles_project_id_fkey TO project_user_role_project_id_fkey;
ALTER TABLE project_user_role RENAME CONSTRAINT project_user_roles_user_id_fkey TO project_user_role_user_id_fkey;
ALTER TABLE project_user_role
    RENAME CONSTRAINT project_user_roles_role_code_role_scope_fkey TO project_user_role_role_code_role_scope_fkey;
ALTER TABLE project_user_role RENAME CONSTRAINT project_user_roles_role_scope_check TO project_user_role_role_scope_check;
ALTER TABLE project_user_role RENAME CONSTRAINT project_user_roles_project_id_not_null TO project_user_role_project_id_not_null;
ALTER TABLE project_user_role RENAME CONSTRAINT project_user_roles_user_id_not_null TO project_user_role_user_id_not_null;
ALTER TABLE project_user_role RENAME CONSTRAINT project_user_roles_role_code_not_null TO project_user_role_role_code_not_null;
ALTER TABLE project_user_role
    RENAME CONSTRAINT project_user_roles_role_scope_not_null TO project_user_role_role_scope_not_null;

ALTER TABLE system_initialization RENAME CONSTRAINT system_initializations_pkey TO system_initialization_pkey;
ALTER TABLE system_initialization
    RENAME CONSTRAINT system_initializations_name_not_null TO system_initialization_name_not_null;
ALTER TABLE system_initialization
    RENAME CONSTRAINT system_initializations_completed_at_not_null TO system_initialization_completed_at_not_null;

-- Indexes. The constraint renames above already moved the primary key and unique
-- indexes; this is the only index without a constraint.

ALTER INDEX project_user_roles_user_id_idx RENAME TO project_user_role_user_id_idx;

-- Nothing may keep an old prefix: a name this file did not expect stops the migration.

DO $$
DECLARE
    leftover TEXT;
BEGIN
    SELECT string_agg(name, ', ' ORDER BY name) INTO leftover
    FROM (
        SELECT conname AS name FROM pg_constraint WHERE connamespace = 'public'::regnamespace
        UNION ALL
        SELECT indexname FROM pg_indexes WHERE schemaname = 'public'
    ) AS names
    WHERE name LIKE 'users\_%' OR name LIKE 'projects\_%' OR name LIKE 'roles\_%'
       OR name LIKE 'user\_roles\_%' OR name LIKE 'project\_user\_roles\_%'
       OR name LIKE 'system\_initializations\_%';

    IF leftover IS NOT NULL THEN
        RAISE EXCEPTION 'Names with an old table prefix remain: %', leftover;
    END IF;
END
$$;
