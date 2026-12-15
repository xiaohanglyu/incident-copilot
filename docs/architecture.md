## Technology choices

### Backend

| Choice | Why |
|---|---|
| Java 25 | Virtual threads and ScopedValue for concurrent investigations |
| Spring Boot | Mature ecosystem for integrations; team familiarity |
| Spring AI | One API for local and remote models; built-in tool execution is disabled so the application owns the investigation loop |
| Spring Security with OIDC | Every record entry needs an actor; organizations already have identity providers |
| Spring Session with Redis | Backend instances share pending OIDC sign-ins and login sessions. Valid sessions survive backend restarts while their Redis entries remain available. |
| PostgreSQL with pgvector | Stores local user profiles, role assignments, the append-only incident record, knowledge for retrieval, and background jobs |
| Flyway | Versioned, reviewable schema changes |
| OpenTelemetry | A trace for every model call and tool call, with token usage |
| Apache Tika | Teams bring existing runbooks and postmortems in many formats |
| Slack Bolt | Stakeholder updates and approvals where the incident is discussed |

### Frontend

| Choice | Why |
|---|---|
| React + TypeScript | Approvals, the live investigation trail, status views, and postmortem review need an interactive interface |
| Vite | Fast builds with minimal configuration |

### Build, test, and run

| Choice | Why |
|---|---|
| Maven | Standard Java build with mature plugin support |
| Spotless (Eclipse formatter, tabs) | Formatting enforced in CI, not by convention |
| JUnit 5, Testcontainers, ArchUnit | Integration tests use isolated PostgreSQL, Redis, and Keycloak instances. Architecture tests enforce module boundaries. |
| GitHub Actions | CI with runner and action versions pinned |
| Docker Compose | Starts PostgreSQL, Redis, and Keycloak locally. The backend runs on the host with Maven. |
| Keycloak | OIDC provider for local development |
