# Incident Copilot frontend

The React, TypeScript and Vite application. See the
[frontend architecture](../docs/architecture.md#frontend) and
[feature 004](../docs/specs/v1.0/004-frontend-foundation.md).

It runs without signing in and without the backend. Sign-in, session state and
permissions arrive in feature 005.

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
npm run test:e2e                # Playwright: routing and layouts on two phones and a desktop
npm run build                   # type-check, then write static files to dist/
```

## Backend during development

The development server forwards these paths to Spring Boot, so the browser
sees one origin: `/api`, `/oauth2`, `/login/oauth2`, `/logout`,
`/sign-in-error.html` and `/signed-out.html`. Other paths go to the React app.

The backend is expected at `http://localhost:8080`. Point elsewhere with
`BACKEND_URL`:

```bash
BACKEND_URL=http://localhost:9090 npm run dev
```

With the [backend running](../README.md#run-it-locally),
`curl -i http://localhost:5173/api/v1/me` returns the backend's `401`.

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
| `e2e/` | Playwright tests and a small stand-in backend for the proxy test |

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

Use `listQueryOptions` for paged lists. Its query key holds the scope, filters,
page and size, so each list has its own cache entry. After a write, invalidate
`pathQueryKey(path)` through `useApiMutation`.

## Browser tests

Playwright starts its own servers, so stop nothing first: two Vite servers on
ports 5174 and 5175 and a stand-in backend on 18091. One Vite server points at a
backend that is down, to check that the shell makes no backend requests. The
other points at the stand-in, to check that the proxy passes API responses and
redirects through unchanged.
