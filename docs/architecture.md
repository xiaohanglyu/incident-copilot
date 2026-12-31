# Architecture

Incident Copilot runs a React frontend and a single Spring Boot backend.
The backend enforces permissions, owns database writes, and calls model providers
and MCP servers.

## Repository layout

| Path | Responsibility |
|---|---|
| [backend/](../backend/) | Spring Boot application, database migrations, and Java tests |
| [frontend/](../frontend/) | Web application, component tests, and browser tests |
| [compose.yaml](../compose.yaml) | Local PostgreSQL, Redis, and Keycloak services |
| [compose.live.yaml](../compose.live.yaml) | Isolated services for full-stack browser tests |
| [.env.example](../.env.example) | Configuration shared by Compose and the local backend |
| [keycloak/](../keycloak/) | Realm, client, and test account definitions |
| [postman/](../postman/) | API checks and local Postman environment |
| [scripts/](../scripts/) | Database verification scripts |
| [.github/workflows/](../.github/workflows/) | Continuous integration |
| [docs/](./) | Product, engineering, and operations guides and feature specs |

## Backend packages

The [Java source tree](../backend/src/main/java/dev/xiaohanglyu/incidentcopilot/)
groups code by domain, then by responsibility within each domain.

| Package | Responsibility |
|---|---|
| `authentication` | OIDC sign-in, user identity, session handling, logout, and CSRF protection |
| `access` | Users, projects, memberships, role assignments, and permission checks |
| `incident` | Incident reports, search, status transitions, investigator access, and event history |
| `agent` | Agent loop: model decisions, tool calls, limits, and the final answer for one investigation question |
| `investigation` | Incident conversations, message history, model context, and reply processing |
| `knowledge` | Project knowledge bases, their documents, Markdown drafts, and immutable publications |
| `chat` | Single-prompt Project Chat with a complete or streamed reply and no saved conversation, and the event stream format both chats use |
| `model` | Configured providers and models, connection checks, and model calls for both chat features |
| `tool` | Built-in tool contracts, global and project catalogs, and audited read-only execution within investigation sessions |
| `mcp` | Global MCP templates with their version history, and each project's connections with encrypted credentials, connection tests, and upgrades |
| `common` | Shared errors, request identifiers, logging, and pagination |

## Frontend structure

Paths are relative to [frontend/src/](../frontend/src/).

| Path | Responsibility |
|---|---|
| `app/` | Routes, navigation, and the shared application layout |
| `features/home/`, `features/not-found/` | Home page and unmatched routes |
| `features/session/`, `features/access/` | Sign-in state, sign-in error and signed-out pages, account controls, and permission-based UI |
| `features/users/`, `features/admin-projects/` | User and project administration |
| `features/projects/`, `features/members/` | Project selection, project details, and membership management |
| `features/incidents/`, `features/investigation/` | Incident lists, reports, details, and investigation conversations |
| `features/knowledge/` | Knowledge bases, document lists and settings, published documents with their version history, and the Markdown draft editor with its preview |
| `features/model-registry/`, `features/project-chat/` | Provider and model inspection, connection checks, and Project Chat |
| `features/tools/` | Global and project tool catalogs and manual tests in a selected investigation session |
| `features/mcp-templates/`, `features/mcp-connections/` | MCP template administration and version history, and a project's MCP connections |
| `api/` | Session-aware requests, CSRF headers, response decoding, and error handling |
| `components/`, `lib/` | Reusable controls, form fields, query states, and UI utilities |
| `fixtures/`, `test/` | Development-only UI examples and shared test support |

## Technology choices

### Backend

| Technology | Why |
|---|---|
| Java 25 | Virtual threads let provider connection checks wait for network responses without tying up platform threads. |
| Spring Boot | One framework handles HTTP routing, validation, transactions, and health checks. |
| Spring Security with OIDC | The backend delegates sign-in to an identity provider and keeps tokens out of the browser application. |
| Spring Session with Redis | Backend instances share pending sign-ins and login sessions. |
| PostgreSQL and Spring JDBC | Explicit SQL and transactions keep incident changes and their audit events consistent. |
| Flyway | Versioned migrations make schema changes reproducible across environments. |
| Jackson, Jakarta Validation and Victools | Tool input records define how arguments are decoded, validated and published as JSON Schema. |
| Spring AI | Both chat features use a shared interface to call OpenAI-compatible providers. The backend runs the requested tools itself, so its limits and records always apply. |
| MCP Java SDK | It handles the Streamable HTTP transport and the MCP handshake when the backend tests a connection. |

### Frontend

| Technology | Why |
|---|---|
| React and TypeScript | Typed components share UI behavior across project and incident screens. |
| React Router | Nested routes keep the active project in the URL across its pages. |
| TanStack Query | Shared query keys let views refresh affected server data after a change. |
| Fetch API and server-sent events | Project Chat and investigation chat can stream a reply over the same authenticated POST that submits the prompt. |
| Tailwind CSS, shadcn/ui, and Lucide | Shared styles, controls, and icons keep screens consistent. |
| react-markdown and remark-gfm | Investigation replies and document previews render as formatted text without running embedded HTML. |
| remark-math, rehype-katex, and KaTeX | The browser renders equations alongside the text that explains them. |
| Vite | The development proxy keeps API and sign-in requests on the frontend origin. |

### Build and verification

| Technology | Why |
|---|---|
| Maven and JUnit | Backend builds run unit and integration tests in separate phases. |
| Testcontainers | Backend integration tests use isolated dependencies without touching local development data. |
| Vitest and Playwright | Component tests cover UI behavior, while browser tests exercise workflows across screens. |
| Docker Compose and Keycloak | Local development and full-stack tests use repeatable service configurations and test identities. |
| GitHub Actions | CI runs backend, frontend, and full-stack checks on proposed changes. |

## Component interactions

### Sign-in and application requests

```mermaid
flowchart LR
    Browser[Browser] <-->|Sign-in redirects| IdP[OIDC provider]
    Browser -->|Session cookie plus CSRF token for writes| API[Spring Boot]
    API -->|JSON or a chat event stream| Browser
    API -->|Code exchange and identity checks| IdP
    API <-->|Pending sign-ins and sessions| Redis[(Redis)]
    API <-->|Accounts, projects, incidents and investigation history| DB[(PostgreSQL)]
    API -->|Prompts and conversation context| Provider[Model provider]
    Provider -->|Replies| API
    API -->|Connection tests| MCP[MCP server]
```

### Manual tool tests

The backend checks the assigned investigator and session before resolving the tool.
It records the attempt, runs the handler with a deadline, and saves the outcome
before returning the result. Incident tools reuse the caller’s incident queries.
A test sends no model request and writes no messages or incident events.

### MCP connection tests

A test opens an MCP session and requests the tool list outside any database
transaction. The backend checks the server's address before each request and follows
no redirects. The HTTP client looks the address up again, so also restrict outbound
traffic at the network. The backend stores the result only if the tested settings are
still the current ones and no test that started later has been stored. An upgrade
tests the proposed settings first and saves them together with the new template
version.

### Investigation messages

The model call runs outside the database transaction. The server builds each
call: the global system prompt with the agent loop's rules, the incident as it
stands, the completed exchanges from the same session, and the new prompt. Only
the investigator's messages and the replies are saved.

The agent loop then answers the question. In each round the model either gives a
final answer or requests tools. The backend runs the requested tools one at a time
and sends the results back for the next round. When a limit on rounds, tool calls, or
consecutive failures is reached, the model gets one last call without tools to
summarize. One deadline covers the whole question. Before each model call the server
checks that the sender may still send. The model is offered the available read-only
tools the sender may use, whatever their source. Tool requests and results stay in
memory for that question and are never saved.

Both reply modes run the same loop and stream from the provider. Only the final
answer reaches the reader.

A streamed reply uses the same pending row. About every 250 ms the server checks
that the sender may still send, saves the text so far, and only then sends that
text on. So a reload never shows less than the reader saw. Stop or a disconnect
ends the reply `INTERRUPTED`, and a provider error or timeout ends it `FAILED`.
Both keep the saved text.

```mermaid
sequenceDiagram
    participant UI as Incident page
    participant API as Spring Boot
    participant DB as PostgreSQL
    participant Model as Model provider
    participant Tools as Tool execution
    UI->>API: Send a message
    API->>DB: Check project access and lock the incident
    API->>API: Check permissions, version, and model availability
    alt Request rejected
        API->>DB: Roll back
        API-->>UI: Return error
    else Request accepted
        API->>DB: Read session history
        API->>DB: Commit incident and session changes with the message pair
        API->>Model: Send system prompt, incident, completed turns, and current prompt
        loop Until a final answer or a limit
            Model-->>API: Tool requests
            API->>Tools: Run each request and record its outcome
            Tools-->>API: Results or safe errors
            API->>Model: Send the results
        end
        Model-->>API: Final answer or failure
        API->>DB: Finalize the reply only if still pending
        API-->>UI: Return saved reply or error
    end
```
