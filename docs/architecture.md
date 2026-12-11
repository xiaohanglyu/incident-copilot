## Technology choices

### Backend

| Choice | Why |
|---|---|
| Java 25 | Virtual threads and ScopedValue for concurrent investigations |
| Spring Boot | Mature ecosystem for integrations; team familiarity |
| Spring AI | One API for local and remote models; built-in tool execution is disabled so the application owns the investigation loop |
| Spring Security with OIDC | Every record entry needs an actor; organizations already have identity providers |
| PostgreSQL with pgvector | One store for the append-only incident record, knowledge retrieval, and background jobs |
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
| JUnit 5, Testcontainers, ArchUnit | Real PostgreSQL in integration tests; module boundaries enforced by tests |
| GitHub Actions | CI with runner and action versions pinned |
| Docker Compose | One command to run the application, PostgreSQL, Keycloak, a local model, and the fault lab |
| Keycloak | OIDC provider for local development |