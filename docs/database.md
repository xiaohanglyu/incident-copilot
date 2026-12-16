# Database

## Storage

PostgreSQL 18.7 stores application records. Redis stores pending sign-ins and sessions.
The [Flyway migrations](../backend/src/main/resources/db/migration/) define the current schema.

Locally, Compose keeps the data in the named volume `postgres-data-18`, mounted at
`/var/lib/postgresql`. The 18.7 image writes its files under `/var/lib/postgresql/18/docker`,
so a later major version gets its own folder in the same place. Data survives
`docker compose down` and a recreated container. Only `docker compose down --volumes`
deletes it.

A fresh database needs nothing extra: `docker compose up -d`, then start the backend,
and Flyway applies every migration. The live Playwright suite keeps its database in
`tmpfs`, and integration tests use their own containers, so neither touches this volume.

## Design Conventions

### Naming

- Use lowercase `snake_case` for database objects.
- Use singular table and column names, such as `project` and `project_id`.
- Avoid reserved words. Use `app_user` for application users.
- Name user references by action when the actor matters, such as `created_by`.
- End timestamp names with `_at`, such as `occurred_at`.
- Name indexes and constraints after the table and relevant columns, such as `project_user_role_user_id_idx`.

### Primary Keys

- Use a database-generated `id UUID` for entities.
- Use a stable code for a fixed catalog such as `role`.
- Use a composite key when the combination of columns identifies an assignment.
- Give business identifiers their own uniqueness constraint at the required scope.

- Give a database-generated UUID key the default `uuidv7()`. PostgreSQL 18 has it built
  in, so no extension is needed. V4 sets it on `app_user.id` and `project.id`.
- Never rewrite existing keys. Rows created before V4 keep their UUID v4 keys, so a
  table holds both versions. Code must accept any UUID, and never read time or order
  from one: sort by `created_at`, and use `id` only as the tie-breaker.
- HTTP request IDs are not database keys. They stay random UUID v4.

### Foreign Keys

- Match the referenced column's type and reference a primary or unique key.
- Include the project ID in a composite foreign key when a relationship must stay within one project.
- Use `NO ACTION` by default. Use `ON DELETE CASCADE` only when dependent rows must disappear with their parent.

### Data Types

| Value | Preferred type |
|---|---|
| Entity identifier | `UUID` |
| Free text | `TEXT` |
| Text with a business length limit | `VARCHAR(n)` |
| Fixed set of states | `TEXT` with a `CHECK` constraint |
| Point in time | `TIMESTAMPTZ` |
| Version counter | `BIGINT` |

### Constraints

- Mark required fields `NOT NULL`. Reject blank text separately when empty values are invalid.
- Enforce uniqueness in the database, including composite business keys.
- Use `CHECK` for rules within a row, such as requiring both disable fields on a disabled account.
- Protect rules spanning several rows in a transaction when a constraint cannot express them.

### Indexes

- Choose indexes from actual lookup, join, filter, and sort patterns.
- Check whether an existing primary or unique key already covers the query.
- Index the referencing side of a foreign key when joins or parent changes need it.
- Use a unique tie-breaker for paginated queries, such as `ORDER BY created_at DESC, id`.

### Audit Fields

- Use `created_at` and `updated_at` on mutable entities.
- Update `updated_at` when the tracked data changes.
- Record the actor and timestamp for auditable actions.
- Keep event history append-only. Use explicit timestamps for business chronology.

### Concurrency

- Commit related writes and their audit events in one transaction.
- Use optimistic locking when concurrent edits could overwrite user changes.
- Match the expected `version` and increment it in the same update. Reject stale writes.
- Serialize competing writes when necessary to protect a rule across rows.
  Access management uses a transaction-scoped advisory lock for this purpose.

## Data Model

The diagram uses the planned singular names. The table below maps them to the current schema.

### Entity Relationships

```mermaid
erDiagram
    app_user ||--o{ user_role : holds
    role ||--o{ user_role : "GLOBAL"
    app_user ||--o{ project : creates
    project ||--o{ project_user_role : contains
    app_user ||--o{ project_user_role : holds
    role ||--o{ project_user_role : "PROJECT"
    app_user o|--o{ app_user : disables
    project ||--o{ incident : contains
    app_user ||--o{ incident : "creates, investigates"
    incident ||--|{ incident_event : records
    app_user ||--o{ incident_event : acts
```

### Tables

| Table | Before V5 | Primary key | Purpose |
|---|---|---|---|
| `app_user` | `users` | `id` | Stores account state and session version. The OIDC pair `(issuer, subject)` identifies a user. Email can repeat. |
| `project` | `projects` | `id` | Stores the unique project name, status, and creator. Ownership comes from role assignments. |
| `role` | `roles` | `code` | Defines each role and its scope. V3 seeds global `ADMIN` and project roles `PROJECT_OWNER`, `ON_CALL_ENGINEER`, and `STAKEHOLDER`. |
| `user_role` | `user_roles` | `(user_id, role_code)` | Assigns global roles to users. |
| `project_user_role` | `project_user_roles` | `(project_id, user_id, role_code)` | Assigns project roles. A user belongs to a project while they hold at least one role there. |
| `system_initialization` | `system_initializations` | `name` | Records completed one-time operations such as `BOOTSTRAP_ADMIN`. |
| `incident` | — | `id` | Stores one incident: its project, reported details, `severity`, `status`, creator, investigator and `version`. `incident_number` is unique. |
| `incident_event` | — | `id` | Stores the incident's history, one row per incident version. `(incident_id, version)` is unique. |

Both assignment tables enforce role scope through a composite foreign key
from `(role_code, role_scope)` to `role(code, scope)`.

The primary key of `project_user_role` supports lookups by project.
The separate index `project_user_role_user_id_idx` supports finding all projects for one user.

### Incidents since V6

V6 adds `incident` and `incident_event`, with `uuidv7()` keys.

- An incident never moves to another project, and every query names both IDs.
- `incident_number` is `INC-XXXX-XXXX-XXXX`, the lowest 60 bits of `id` in Crockford
  Base32. It is unique in one database only. When a new number is taken, the backend
  tries a new ID, at most three more times.
- `affected_services` is a `TEXT[]` of free-text names and may be empty. `occurred_at`
  may be null: the reporter may not know either yet.
- Every change raises `incident.version` by one and inserts the event for that version,
  in one transaction. The update matches the version the client read, so of two changes
  from the same version only one is kept. The other is a `409`.
- `incident_event` is append-only. A trigger refuses every `UPDATE` and `DELETE`. Each
  `event_type` stores only its own fields: `CREATED` the new status `OPEN`,
  `DETAILS_UPDATED` no status, `STATUS_CHANGED` both statuses and an optional reason.
- `incident_project_id_created_at_idx` serves the incident list, newest first.
- V7 adds the status `CANCELLED`, for a false alarm, a duplicate, or a report made by
  mistake. The database refuses a cancellation event without a reason.

### Singular names since V5

V5 renamed the tables from their plural names to the ones above. Constraints and
indexes got the new prefix too, such as `users_pkey` to `app_user_pkey`. Only names
changed: rows, IDs, defaults and what the constraints enforce are the same, and so are
the column names and `flyway_schema_history`.

- Stop every backend that still uses the old names before a new one starts and runs V5.
  An old backend fails on the renamed tables.
- V5 runs in one transaction. If a table is missing or a new name is already taken,
  nothing is renamed, the old tables stay as they were, and startup stops.
- A SQL query you keep outside the repository must use the new names too.

## Upgrade from PostgreSQL 17.2

Do this once, if your local data was created before the move to 18.7. Your old data is
in the volume `incident-copilot_postgres-data`. The new Compose file uses a new, empty
volume, so the backend must not start until the data has been restored there. If it
does, it creates an empty schema: see [Recovery](#recovery).

Keep the backup outside the repository, readable only by you. The commands read the
database settings from `.env` without printing them. Run them from the repository root.

```bash
set -a; . ./.env; set +a
DB_NAME=${DB_NAME:-incident_copilot}; DB_USERNAME=${DB_USERNAME:-incident_copilot}
mkdir -m 700 -p ~/incident-copilot-upgrade
```

1. **Pause writes.** Stop the backend. Then start 17.2 on the old volume, under a
   different name, on a private network, without a published port, and record what it
   holds:

   ```bash
   docker compose stop postgres
   docker network create incident-copilot-upgrade
   docker run -d --name incident-copilot-postgres-17 --network incident-copilot-upgrade \
     -v incident-copilot_postgres-data:/var/lib/postgresql/data postgres:17.2
   docker exec -i incident-copilot-postgres-17 psql -At -U "$DB_USERNAME" -d "$DB_NAME" \
     < scripts/postgres-upgrade-check.sql > ~/incident-copilot-upgrade/source.txt
   ```

   `source.txt` holds row counts and fingerprints of every ID, reference and Flyway
   checksum. Its last line must show three migrations: the source is at V3.

2. **Export** with 18.7's `pg_dump`, into a file only you can read:

   ```bash
   PGPASSWORD="$DB_PASSWORD" docker run --rm -e PGPASSWORD --network incident-copilot-upgrade \
     -v ~/incident-copilot-upgrade:/backup postgres:18.7 sh -c \
     'umask 077 && pg_dump -Fc -h incident-copilot-postgres-17 -U "$0" -d "$1" -f /backup/incident_copilot.dump' \
     "$DB_USERNAME" "$DB_NAME"
   ```

3. **Create the 18.7 cluster.** Compose starts it on the new volume, with the database
   and owner from `.env`. It never touches the 17.2 volume. Check that it is empty:

   ```bash
   docker compose up -d postgres
   docker compose exec postgres sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -c "\dt"'
   ```

   You should see `Did not find any tables.`

4. **Restore**, stopping at the first error. The backend is still off:

   ```bash
   docker compose cp ~/incident-copilot-upgrade/incident_copilot.dump postgres:/tmp/incident_copilot.dump
   docker compose exec postgres sh -c \
     'pg_restore --exit-on-error -U "$POSTGRES_USER" -d "$POSTGRES_DB" /tmp/incident_copilot.dump; status=$?; rm /tmp/incident_copilot.dump; exit $status'
   ```

5. **Compare** the target with the source. `diff` must print nothing:

   ```bash
   docker compose exec -T postgres sh -c 'psql -At -U "$POSTGRES_USER" -d "$POSTGRES_DB"' \
     < scripts/postgres-upgrade-check.sql > ~/incident-copilot-upgrade/target.txt
   diff ~/incident-copilot-upgrade/source.txt ~/incident-copilot-upgrade/target.txt && echo "match"
   ```

6. **Start the backend** only after they match. Flyway applies V4 to V7 and nothing else.

7. **Verify** before you write anything:

   ```bash
   curl -s http://localhost:8080/actuator/health     # "status":"UP"
   docker compose exec postgres sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" \
     -c "SELECT version, success FROM flyway_schema_history ORDER BY installed_rank"'
   ```

   Versions 1 to 7 should all be `t`. Sign in and open a project you had before. A
   project you create now gets a UUID v7 key, starting with a timestamp; old keys stay
   as they were. Then resume work.

When everything works, remove the 17.2 container and network. Keep the old volume and
the backup until you are sure you will not need to go back:

```bash
docker rm -f incident-copilot-postgres-17 && docker network rm incident-copilot-upgrade
# Later, once you are sure:
# docker volume rm incident-copilot_postgres-data && rm -r ~/incident-copilot-upgrade
```

`PostgresUpgradeIT` runs the same steps against containers on every `mvn verify`.

### Recovery

- **Export, restore or compare fails.** The 17.2 volume is untouched. Fix the cause,
  then empty the target and start again from step 3:
  `docker compose rm -sf postgres && docker volume rm incident-copilot_postgres-data-18`.
  This deletes only the new volume.
- **The target is unexpectedly empty, or the backend started before the restore.**
  Stop the backend. Check that `docker compose config` mounts `postgres-data-18`, empty
  the target as above, and restore from the backup before starting the backend again.
- **Verification fails before you resume writes.** Go back to 17.2: stop the backend,
  `docker compose down`, `docker rm -f incident-copilot-postgres-17` (two servers must
  never use one volume), check out the previous version of the application and
  `compose.yaml`, and run `docker compose up -d`. It uses the untouched 17.2 volume.
- **The 18.7 database has accepted new writes.** Going back would lose them. Stop the
  backend, find the rows created since the switch (by `created_at`), and copy them to
  17.2 before switching back. Their UUID v7 keys are valid there too.

## Schema Changes

1. Add a new `V<n>__<description>.sql` migration. Leave applied migrations unchanged.
2. Test the migration on an empty database and a copy of the previous schema with existing rows.
3. Update the data model above and cover new constraints in integration tests.
4. Run `mvn -f backend/pom.xml verify` with Docker available. See the [testing guide](testing.md).

At startup, Flyway checks migration history in `flyway_schema_history` and applies
pending migrations. Validation or migration failure stops startup. If startup stops on a
checksum mismatch, someone edited an applied migration: restore the original file from
Git instead of changing the history. Automatic baselining of a nonempty schema without
Flyway history is disabled.
