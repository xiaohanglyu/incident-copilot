# 001-003 - PostgreSQL 18 and UUID v7

## Goal

Upgrade local and test databases to PostgreSQL 18.7 and generate UUID v7 primary keys without changing existing IDs.

## Requirements

- Pin `postgres:18.7` in `compose.yaml`, `compose.live.yaml`, and standard Testcontainers fixtures.
- Use PostgreSQL 17.2 only as the source for upgrade tests.
- Mount `postgres-data-18` at `/var/lib/postgresql` locally.
- Mount `tmpfs` at the same path for live tests.
- Run all Flyway migrations on fresh installations.
- Add `V4__use_uuid_v7_for_primary_keys.sql` to set `DEFAULT uuidv7()` on `users.id` and `projects.id`.
- Use the same default for future database-generated UUID primary keys.
- Accept existing UUID v4 and new UUID v7 values throughout the application.
- Document setup, storage, upgrade checks, recovery, and key generation.

## Constraints

- Keep PostgreSQL `uuid` columns, Java `UUID` fields, and API UUID strings.
- Let PostgreSQL generate IDs without extensions or new dependencies.
- Keep `UUID.randomUUID()` for HTTP request IDs.
- Preserve authentication, authorization, pagination, and sort order.
- Use explicit timestamps for business events.
- Leave applied migrations unchanged.
- Fail startup if `uuidv7()` is unavailable or Flyway validation or migration fails.
- Isolate live and upgrade tests from developer volumes.
- Keep credentials and backups out of logs and source control.

**Local upgrade from 17.2**

1. Pause writes and record source row counts and Flyway history.
2. Export a protected archive with PostgreSQL 18.7's `pg_dump -Fc`.
3. Create a separate 18.7 cluster with the configured database and owner. Never reuse the 17.2 data directory.
4. Restore with `pg_restore --exit-on-error` before starting Spring Boot.
5. Compare row counts, IDs, relationships, and Flyway history with the source.
6. Start the backend only after the restored data matches.
7. Verify migrations, backend health, and project access before resuming writes.

**Recovery**

- Retain the original volume and backup until verification succeeds.
- If export, restore, or comparison fails, preserve the source and retry with a clean target.
- If the target is unexpectedly empty, check the volume and restore the archive before startup.
- If verification fails before writes resume, restore the previous application, Compose configuration, and 17.2 volume.
- If the target has accepted new writes, pause writes and reconcile changes before switching back.

## Acceptance Criteria

- [ ] A fresh PostgreSQL 18.7 database applies all migrations successfully.
- [ ] Restarting the backend applies zero additional migrations.
- [ ] Local records survive database container recreation.
- [ ] A populated 17.2 database at V3 retains all user and project IDs after dump, restore, and migration.
- [ ] Project ownership and role grants match the source after upgrade.
- [ ] V1–V3 checksums match the original Flyway history.
- [ ] New users and projects satisfy `uuid_extract_version(id) = 7` on fresh and upgraded databases.
- [ ] Signing in again with the same issuer and subject returns the original UUID v4.
- [ ] After signing in again, a UUID v4 user can still access the UUID v7 project they created.
- [ ] A simulated upgrade failure leaves the original test database usable.
- [ ] API access tests pass with mixed UUID versions.
- [ ] Pagination tests pass with mixed UUID versions.
- [ ] Generated HTTP request IDs remain UUID v4.
- [ ] Maven verification passes on PostgreSQL 18.7.
- [ ] Live Playwright passes on PostgreSQL 18.7.
- [ ] Live and upgrade tests leave developer volumes untouched.
