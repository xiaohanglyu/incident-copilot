# Database

## Storage

PostgreSQL stores application records. Redis stores pending sign-ins and sessions.
The [Flyway migrations](../backend/src/main/resources/db/migration/) define the current schema.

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

| Schema | Default for generated UUID keys |
|---|---|
| Current (V3) | `gen_random_uuid()` generates UUID v4. |
| Planned [PostgreSQL 18 upgrade](specs/v1.0/001-003-postgresql-18-and-uuid-v7.md) | `uuidv7()` generates UUID v7 for new rows. Existing IDs remain unchanged. |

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
```

### Tables

| Target table | Current table (V3) | Primary key | Purpose |
|---|---|---|---|
| `app_user` | `users` | `id` | Stores account state and session version. The OIDC pair `(issuer, subject)` identifies a user. Email can repeat. |
| `project` | `projects` | `id` | Stores the unique project name, status, and creator. Ownership comes from role assignments. |
| `role` | `roles` | `code` | Defines each role and its scope. V3 seeds global `ADMIN` and project roles `PROJECT_OWNER`, `ON_CALL_ENGINEER`, and `STAKEHOLDER`. |
| `user_role` | `user_roles` | `(user_id, role_code)` | Assigns global roles to users. |
| `project_user_role` | `project_user_roles` | `(project_id, user_id, role_code)` | Assigns project roles. A user belongs to a project while they hold at least one role there. |
| `system_initialization` | `system_initializations` | `name` | Records completed one-time operations such as `BOOTSTRAP_ADMIN`. |

Both assignment tables enforce role scope through a composite foreign key
from `(role_code, role_scope)` to `role(code, scope)`.

The primary key of `project_user_role` supports lookups by project.
The separate index on `user_id` supports finding all projects for one user.

## Schema Changes

1. Add a new `V<n>__<description>.sql` migration. Leave applied migrations unchanged.
2. Test the migration on an empty database and a copy of the previous schema with existing rows.
3. Update the data model above and cover new constraints in integration tests.
4. Run `mvn -f backend/pom.xml verify` with Docker available. See the [testing guide](testing.md).

At startup, Flyway checks migration history in `flyway_schema_history` and applies
pending migrations. Validation or migration failure stops startup. Automatic
baselining of a nonempty schema without Flyway history is disabled.
