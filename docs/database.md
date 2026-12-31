# Database

## Storage

| Engine | Responsibility |
|---|---|
| PostgreSQL 18.7 | Application records and Flyway schema history |
| Redis 8.4.4 | Pending sign-ins and login sessions |

[Compose](../compose.yaml) mounts `postgres-data-18` at `/var/lib/postgresql`.
PostgreSQL writes to `18/docker` under that mount. The volume survives container
replacement and `docker compose down`. **`docker compose down --volumes` deletes it.**
Live Playwright tests use `tmpfs`, and integration tests use isolated containers.

## Design Conventions

| Area | Convention |
|---|---|
| Names | Use lowercase `snake_case`, singular table and column names, and no reserved words. Name actor references by action (`created_by`) and timestamps with `_at`. |
| Index and constraint names | Include the table and relevant columns, as in `project_user_role_user_id_idx`. |
| Primary keys | Use `id UUID DEFAULT uuidv7()` for entities, stable codes for fixed catalogs, and composite keys for assignments. |
| UUID compatibility | Preserve existing keys and accept any UUID version. Use timestamps for chronology and `id` only to break ties. |
| Foreign keys | Match the type of a primary or unique key. Include `project_id` in composite references that must stay within a project. Default to `NO ACTION` and cascade deletes only for dependent rows that must disappear with their parent. |
| Types | Use `TEXT` for free text, `VARCHAR(n)` for business length limits, `TEXT` with `CHECK` for fixed states, `TIMESTAMPTZ` for instants, and `BIGINT` for versions. |
| Constraints | Use `NOT NULL` for required values and separate checks for blank text. Enforce business uniqueness at the required scope and use `CHECK` for rules within a row. |
| Indexes | Check existing keys before indexing lookups, joins, filters, or sorts. Index referencing columns when joins or parent changes need it. Use a unique tie-breaker for pagination. |
| Audit | Maintain `created_at` and `updated_at` on mutable entities. Record the actor and time of auditable actions. Commit changes and append-only events together. |
| Concurrency | Match and increment `version` in one update to prevent lost writes. Reject stale versions. When constraints cannot enforce a cross-row rule, use a transaction and serialize competing writes as needed. |

## Data Model

```mermaid
erDiagram
    system_initialization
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
    incident ||--o{ investigation_session : "is investigated in"
    app_user ||--o{ investigation_session : creates
    investigation_session ||--o{ investigation_message : contains
    app_user ||--o{ tool_execution : attempts
    investigation_session o|--o{ tool_execution : scopes
    project ||--o{ knowledge_base : contains
    app_user ||--o{ knowledge_base : "creates, updates"
    knowledge_base ||--o{ document : groups
    app_user ||--o{ document : "creates, updates"
    document ||--o| document_draft : "is edited in"
    app_user ||--o{ document_draft : "creates, updates"
    document ||--o{ document_version : retains
    document |o--o| document_version : "selects as current"
    app_user ||--o{ document_version : publishes
    mcp_template ||--|{ mcp_template_version : records
    app_user o|--o{ mcp_template_version : saves
    mcp_template_version ||--o{ mcp_connection : configures
    project ||--o{ mcp_connection : owns
    app_user ||--o{ mcp_connection : "creates, updates"
```

| Table | Primary key | Purpose |
|---|---|---|
| `app_user` | `id` | Stores an OIDC identity, account state, and session version. |
| `project` | `id` | Records a project’s unique name, status, and creator. |
| `role` | `code` | Defines a global role (`ADMIN`) or a project role (`PROJECT_OWNER`, `ON_CALL_ENGINEER`, `STAKEHOLDER`). |
| `user_role` | `(user_id, role_code)` | Assigns a global role to a user. |
| `project_user_role` | `(project_id, user_id, role_code)` | Assigns a user a role in one project. |
| `system_initialization` | `name` | Records completion of a one-time operation such as `BOOTSTRAP_ADMIN`. |
| `incident` | `id` | Stores the report, severity, status, creator, investigator, and current version of an incident. |
| `incident_event` | `id` | Records one change per incident version. |
| `investigation_session` | `id` | Stores an incident conversation’s title, selected model, creator, and version. |
| `investigation_message` | `id` | Stores a user message or assistant reply in session order. |
| `tool_execution` | `id` | Records one tool attempt and its outcome by request ID without inputs or results. |
| `knowledge_base` | `id` | Groups a project’s documents under a name and holds their shared AI Retrieval setting. |
| `document` | `id` | Stores a document’s knowledge base, source, AI Retrieval setting, and current version. |
| `document_draft` | `document_id` | Stores the editable title, description, type, tags, and Markdown body of a document. |
| `document_version` | `id` | Records one publication of a document’s content and metadata. |
| `mcp_template` | `id` | Stores a global MCP template’s name, enabled flag, and deletion time. |
| `mcp_template_version` | `id` | Records one saved version of an MCP template’s connection settings. |
| `mcp_connection` | `id` | Stores a project's settings, encrypted credentials, and last test result for one MCP server. |

- **Identity.** `(issuer, subject)` is unique. Multiple accounts can share an email address.
- **Roles.** Both assignment tables reference `role(code, scope)` through `(role_code, role_scope)`.
  Project membership follows role assignments. Ownership requires `PROJECT_OWNER` regardless
  of who created the project. A transaction-scoped advisory lock serializes access changes.
- **Incidents.** Each incident stays in its original project. The list index covers
  `(project_id, created_at DESC, id)`. The `affected_services` array can be empty,
  and `occurred_at` can be null.
- **Incident numbers.** `INC-XXXX-XXXX-XXXX` encodes the low 60 bits of `id` in
  Crockford Base32. A unique constraint applies across all projects in the database.
- **Events.** `(incident_id, version)` is unique. A trigger rejects updates and deletes.
  `CREATED` records `OPEN` at version 1. `DETAILS_UPDATED` carries no status or reason.
  `STATUS_CHANGED` records both statuses. A reason is required for cancellation and
  must be nonblank whenever supplied.
- **Sessions.** Partial unique indexes allow at most one default session per incident
  and one pending reply per session. Model IDs refer to configuration without a foreign
  key so history survives removal of a model.
- **Messages.** Sequence numbers must be positive and unique within a session.
  User messages must be complete and have no model ID. Assistant replies require a model ID.
  Conditional updates prevent late replies from overwriting a final status.
- **Tool executions.** One request can run several tools, so records can share a
  request ID. Rejected attempts omit unverified identifiers. Composite keys
  keep the project, incident, and session consistent. Only a running attempt can
  receive a final outcome.
- **Knowledge.** Deletion sets `deleted_at` and keeps the row. Knowledge base names are
  unique per project and document titles per knowledge base, ignoring case and deleted
  rows. Titles are in `document_draft` and the current `document_version`, and their
  knowledge base is in `document`, so no index can enforce that rule: every knowledge write
  locks the project row first. A document and its draft have separate `revision` numbers,
  which work like `version`.
- **Document versions.** `(document_id, version_number)` is unique. A trigger rejects updates
  and deletes, so versions of deleted documents remain. `draft_revision` is where the next
  draft’s revisions continue, so a save from an older editor never matches a newer draft.
- **MCP templates.** Names are unique regardless of case among templates that are not
  deleted. Soft deletion keeps every version.
- **MCP template versions.** `(template_id, version_number)` is unique. A trigger rejects
  updates and deletes. `headers` is an ordered JSON array of names, default values, and
  secret flags, and a check rejects a default for a secret header. `created_by` is null
  only for the seeded GitHub version.
- **MCP connections.** Names are unique per project, ignoring case and deleted rows.
  `configuration_revision` rises when a setting that a test depends on changes, and a check
  allows a test result only for the current revision. `headers` never holds a secret value.
  `encrypted_credentials` holds every secret, and deletion clears it.

## Schema Changes

At startup, Flyway validates `flyway_schema_history` and applies pending
[migrations](../backend/src/main/resources/db/migration/). Automatic baselining
is disabled. Validation or migration failure stops startup. For a checksum
mismatch, restore the original migration from Git and leave the history intact.

1. Add `V<n>__<description>.sql`. Leave applied migrations unchanged.
2. Test against an empty database and the previous schema with existing rows.
3. Update the data model and cover new constraints in integration tests.
4. Run the [backend verification suite](testing.md#running-tests).
