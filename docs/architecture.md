## Repository layout

The repository contains independently built applications. Run each build
from its module directory and start shared infrastructure from the root.

| Path | Responsibility |
|---|---|
| `backend/` | Spring Boot application, Maven build, Flyway migrations, and Java tests |
| `frontend/` | React application and browser tests, planned for feature 004 |
| `fault-lab/` | Simulated services and scenarios, planned for feature 015 |
| `compose.yaml`, `.env.example`, `keycloak/` | Local dependencies, configuration template, and shared realm definition |
| `postman/`, `docs/`, `.github/` | API checks, specifications, and CI workflows |

## Backend packages

Under `backend/src/main/java/dev/xiaohanglyu/incidentcopilot/`, group 
classes by domain first and by responsibility within each domain.

| Package | Contents |
|---|---|
| `access` | User and project administration, role assignments, and permission checks |
| `authentication` | OIDC configuration, sign-in, session errors, and CSRF endpoints |
| `model` | The model registry (provider and model configuration from `models.yml`, availability, the read-only API) and model invocation: one call to one model, with a deadline, through Spring AI |
| `incident` | Incident management: reporting, search, detail edits, the status lifecycle and its event history |
| `chat` | Project Chat: the models a project member may use, and one prompt sent as JSON or streamed as server-sent events |
| `common` | Shared HTTP errors in `exception`, request IDs in `filter`, and page queries and responses in `pagination` |

See the [package structure specification](specs/v1.0/001-002-backend-package-structure.md).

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

The planned web application in `frontend/` communicates with the backend over HTTP.

| Choice | Why |
|---|---|
| React + TypeScript | Share typed components and API contracts across project administration, investigation, and reporting |
| Vite | Run the development server, proxy backend routes, and build static assets |
| Tailwind CSS + shadcn/ui | Keep layouts, forms, tables, dialogs, and status indicators consistent across screen sizes |
| Lucide React | Use one icon set for navigation, evidence sources, and tool activity |
| React Router | Give projects, incidents, and investigation views stable, linkable URLs |
| TanStack Query | Cache and refresh server data, paginate lists, and invalidate affected queries after writes |
| Fetch API | Send session-authenticated requests and handle CSRF headers and the shared API error format |
| Server-sent events (SSE) | Stream model output and investigation progress from the backend to the browser |

#### Browser and backend

- **Authentication** — Spring Boot acts as the BFF, handling OIDC,
  authorization, and provider credentials. The browser uses a same-origin
  session cookie. Fetch the profile and scoped grants from `/api/v1/me`
  and its role and permission endpoints. Refresh the CSRF token via
  `/api/v1/csrf` after sign-in and include it on all writes, including
  logout. Clear user-scoped caches and close streams on logout or session expiry.

- **Routing** — In development, Vite proxies `/api`, `/oauth2`, `/login/oauth2`,
  `/logout`, and backend sign-in error and signed-out pages to Spring Boot.
  Register browser-facing callback and logout URLs with the local identity
  provider. Redirect successful sign-ins to the frontend while preserving
  backend-only development. Use a single origin in production.

- **Communication** — Use authenticated HTTP for messages and explicit
  approvals, and SSE for responses and progress. Reconnecting must never
  resubmit messages, approvals, or tool executions.

### Build, test, and run

| Choice | Why |
|---|---|
| Maven | Standard Java build with mature plugin support |
| Spotless (Eclipse formatter, tabs) | Formatting enforced in CI, not by convention |
| JUnit 5, Testcontainers, ArchUnit | Integration tests use isolated PostgreSQL, Redis, and Keycloak instances. Architecture tests enforce module boundaries. |
| Vitest | Test frontend logic, component states, and API response handling |
| Playwright | Exercise sign-in, role-based navigation, project access, and streaming investigations in a browser |
| GitHub Actions | CI with runner and action versions pinned |
| Docker Compose | Starts PostgreSQL, Redis, and Keycloak locally. The backend runs on the host with Maven. |
| Keycloak | OIDC provider for local development |
