# Incident Copilot frontend

The React, TypeScript and Vite application. See the
[frontend architecture](../docs/architecture.md#frontend),
[feature 004](../docs/specs/v1.0/004-frontend-foundation.md) and
[feature 005](../docs/specs/v1.0/005-access-management-ui.md).

Everything except the not-found, sign-in error and signed-out pages needs a
signed-in session, so start the backend first. Without it, the app shows
"We couldn't check your session".

## Prerequisites

- Node.js 22.22 or newer, with npm

## Commands

Run these in `frontend/`.

```bash
npm ci                          # install dependencies
npm run dev                     # development server on http://localhost:5173
npm run typecheck               # type-check the app, tests and config
npm test                        # Vitest: components, API client and queries
npx playwright install chromium # once, before the first browser test run
npm run test:e2e                # Playwright with a mocked backend, on two phones and a desktop
npm run test:live               # Playwright against the real stack (see below)
npm run build                   # type-check, then write static files to dist/
```

## Backend during development

The development server forwards these paths to Spring Boot, so the browser
sees one origin: `/api`, `/oauth2`, `/login/oauth2` and `/logout`. Other paths go
to the React app, including `/sign-in-error` and `/signed-out`, where the backend
and the identity provider send the browser after a failed sign-in and after logout.

The backend is expected at `http://localhost:8080`. Point elsewhere with
`BACKEND_URL`:

```bash
BACKEND_URL=http://localhost:9090 npm run dev
```

With the [backend running](../README.md#run-it-locally),
`curl -i http://localhost:5173/api/v1/me` returns the backend's `401`.

## Tests against the real stack

`npm run test:live` checks sign-in, access and membership against real services. It
starts its own copies of everything, so your Compose data is never touched:

1. builds the backend jar,
2. starts PostgreSQL, Redis and Keycloak from `../compose.live.yaml` under a new Compose
   project, on random ports, with fresh random passwords,
3. starts the backend with the `local` profile and Vite on port 5173,
4. starts a small test model on `127.0.0.1` (`e2e-live/test-model-provider.mjs`) for
   Project Chat, and a small MCP server (`e2e-live/test-mcp-server.mjs`) for connection
   tests. The model echoes the prompt and needs no key,
5. runs `e2e-live/` on two phones and a desktop, as `alice`, `bob`, `carol` and `dave`,
6. removes the containers, whether the run passed or not.

You need Docker, Java 25 and Maven. Stop your own `npm run dev` first: sign-in returns
to port 5173, so the suite needs it. Your backend and Compose can keep running.

The run fails if a test fails or is skipped. Arguments go to Playwright:

```bash
npm run test:live -- --project=desktop-1280 --headed
```

When a run fails locally, the backend log stays in a temporary folder whose path the
runner prints. Traces under `test-results/` can hold passwords and cookies of that run.

## Where things go

Code is grouped by feature. Shared code never imports from a feature.

| Path | Contents |
|---|---|
| `src/app/` | Providers, the route table and the shell: sidebar on desktop, drawer on phones, page titles |
| `src/features/<feature>/` | One folder per feature with its pages, components, queries and tests, such as `home` and `not-found` |
| `src/api/` | Shared: `ApiClient` for same-origin requests and CSRF, `RequestError`, response checks, pagination and TanStack Query helpers |
| `src/components/ui/` | Shared shadcn/ui components: button, input, select, table, dialog, sheet, badge, toasts |
| `src/components/` | Shared pieces built on them: loading, empty and error states, status badges, pagination, form fields |
| `src/fixtures/` | Development-only sample screens for components that have no real screen yet |
| `e2e/` | Playwright tests. `mock-backend.ts` imitates the access APIs and their rules in the browser |
| `e2e-live/` | Playwright tests against real services, and `run.mjs`, which starts and removes them |

### Fixtures

`npm run dev`, then open http://localhost:5173/__fixtures. It shows a wide
table, a form with a dialog, status badges and the loading, empty and error
states. The route exists only in development; `npm run build` leaves it and its
sample data out.

### API client

`ApiClient.request` returns the decoded payload, or `undefined` for `204`. A
failure is a `RequestError` whose `kind` tells `401` (`unauthenticated`) from `403`
(`forbidden`), network failures and invalid responses. It keeps the status, the
request ID and the backend's `ApiError`.

Writes load the CSRF token from `/api/v1/csrf` on first use and send it under
the header name the backend returns. Call `refreshCsrfToken()` after sign-in and
`discardCsrfToken()` on sign-out. If the token cannot be loaded, the write is not
sent. Nothing is retried automatically: reads offer a retry button, and writes
run again only when the user asks.

Each feature module defines its paged lists as a `ListResource`: the request path,
the item decoder and a key that names the resource and its user and project scope,
such as `memberList(userId, projectId)`. Use `listQueryOptions` for one page and
`infiniteListQueryOptions` for lists that load more pages into one entry. Both
normalize filters, page and size once and use the result for the cache key and
the request, so equivalent requests share an entry and different ones never do.
After a write, invalidate the list's key, such as `memberKeys.lists(userId, projectId)`,
to refresh every filter and page of that list and nothing outside its scope.

`ApiClient.open` sends the same request but returns the raw `Response`, for a body
that arrives in pieces. Project Chat uses it to read the reply stream, and
`Session.open` adds the session's checks on top. Pass a `signal` to stop the request.

## Browser tests

Playwright starts its own servers, so stop nothing first: two Vite servers on
ports 5174 and 5175 and a stand-in backend on 18091. One Vite server points at a
backend that is down, to check that the shell makes no backend requests. The
other points at the stand-in, to check that the proxy passes API responses and
redirects through unchanged.
