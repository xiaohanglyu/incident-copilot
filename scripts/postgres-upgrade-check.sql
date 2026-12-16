-- Fingerprints of what a PostgreSQL upgrade must keep: for each table its row count and
-- an md5 of its keys and references, then the Flyway history with its checksums. Run it
-- on the source and on the restored target before the backend starts; the two outputs
-- must be identical. Prints only counts and hashes, no names or emails.
--
-- It reads the plural table names of V3, the version a 17.2 database is at during this
-- upgrade. V5 renames them only after the backend starts on the restored copy.
--
--   psql -At -U <user> -d <database> < scripts/postgres-upgrade-check.sql

SELECT 'users', count(*), md5(coalesce(string_agg(concat_ws('|', id, issuer, subject, status), ',' ORDER BY id), ''))
FROM users
UNION ALL
SELECT 'projects', count(*), md5(coalesce(string_agg(concat_ws('|', id, name, status, created_by), ',' ORDER BY id), ''))
FROM projects
UNION ALL
SELECT 'roles', count(*), md5(coalesce(string_agg(concat_ws('|', code, scope), ',' ORDER BY code), ''))
FROM roles
UNION ALL
SELECT 'user_roles', count(*),
       md5(coalesce(string_agg(concat_ws('|', user_id, role_code), ',' ORDER BY user_id, role_code), ''))
FROM user_roles
UNION ALL
SELECT 'project_user_roles', count(*),
       md5(coalesce(string_agg(concat_ws('|', project_id, user_id, role_code), ','
                               ORDER BY project_id, user_id, role_code), ''))
FROM project_user_roles
UNION ALL
SELECT 'system_initializations', count(*), md5(coalesce(string_agg(name, ',' ORDER BY name), ''))
FROM system_initializations
UNION ALL
SELECT 'flyway_schema_history', count(*),
       md5(coalesce(string_agg(concat_ws('|', version, script, checksum, success), ',' ORDER BY installed_rank), ''))
FROM flyway_schema_history;
