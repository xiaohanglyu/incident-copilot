# 001-004 - Singular Database Table Names

## Goal

Use singular names for all six application tables and their constraints and indexes without changing data or application behavior.

## Requirements

Apply the same names to fresh and upgraded databases.

| Current table | Target table |
|---|---|
| `users` | `app_user` |
| `projects` | `project` |
| `roles` | `role` |
| `user_roles` | `user_role` |
| `project_user_roles` | `project_user_role` |
| `system_initializations` | `system_initialization` |

- Add `V5__rename_application_tables_to_singular.sql` after the V4 UUID v7 migration.
- Rename tables in place with `ALTER TABLE ... RENAME TO`.
- Update table prefixes on all primary key, unique, foreign key, and check constraints, including generated names.
- Check which indexes changed with their constraints before renaming the remaining indexes.
- Rename `project_user_roles_user_id_idx` to `project_user_role_user_id_idx`.
- Update repository queries, first-admin initialization, and operational SQL in the same release.
- Use the table names for each test fixture's schema version.
- In `AccessSchemaIT`, insert into `users` at V2 and verify the migrated row in `app_user`.
- In `AuthenticationOutageIT`, use `app_user` for both outage and recovery.
- Update the database guide when the migration ships.

## Constraints

- Keep database, schema, column, and Flyway history table names unchanged.
- Preserve all rows, IDs, relationships, defaults, and constraint behavior.
- Keep UUID generation, role codes, and access rules unchanged.
- Preserve REST paths, JSON fields, and Java types.
- Stop backend instances that use the old names before migration.
- Leave applied migrations unchanged. On a checksum mismatch, stop startup and restore the original file.
- Run all renames in one transaction. Roll back and fail startup if a source is missing or a target name is taken.
- Block rollout until all queries against the migrated schema use the new names.

## Acceptance Criteria

- [ ] A fresh database contains all six target tables and none of the old tables.
- [ ] An upgrade preserves the contents of all six populated tables.
- [ ] Constraints and indexes use the new table prefixes.
- [ ] Invalid role assignments still fail the database constraints.
- [ ] Signing in returns the existing user's original ID.
- [ ] The first-admin setup does not run again after migration.
- [ ] Existing project memberships grant the same access after migration.
- [ ] A forced name collision leaves every original table accessible under its old name.
- [ ] Restarting the backend applies no additional migrations.
