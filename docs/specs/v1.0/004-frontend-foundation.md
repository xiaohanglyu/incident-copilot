# 004 - Frontend Foundation

## 1. Goal

Give engineers a shared application shell that works on phones and desktops.
Users can open and navigate the shell without signing in or starting the
backend. Later features can reuse its layout, components, and API client.

## 2. Scope

Build the application in `frontend/` using the
[frontend architecture](../../architecture.md#frontend).

- **004** delivers the responsive shell, routing, shared components, API
  client, local development setup, and automated tests.
- **005** owns authentication flows, session state, permissions, and access
  management screens. See the [first browser workflow](005-access-management-ui.md#session-and-navigation).
- **006** adds the model test view and streaming responses.

## 3. Requirements

### 3.1 Application and routing

Use React, TypeScript, and Vite. Document how to start the development
server, run checks and tests, and build static assets in the frontend README.
Proxy backend paths through Vite as defined in the architecture. Keep API
responses and authentication redirects out of the React Router fallback.

Use React Router for a shared layout, a home route at `/`, and a page
for unknown application URLs with a link home. Support direct navigation,
refresh, and browser history. Keep future features out of the navigation
until their routes exist.

### 3.2 Phone and desktop layouts

Use a dark navigation area, a light workspace, and indigo accents for
active controls. Keep the current page identifiable on both
screen sizes. Pair status colors with text.

- On desktop, show the sidebar alongside the workspace.
- On phones, move navigation into a drawer opened from the header.
  Close it on selection, dismissal, or Escape. Keep keyboard focus inside
  the open drawer and restore focus to the trigger on dismissal.
- Let long names and messages wrap. Keep horizontal scrolling within wide
  tables so the page itself never scrolls sideways.
- Keep labels, validation messages, and actions reachable in forms and
  dialogs. Allow vertical scrolling when space is limited. Support touch
  and keyboard operation without requiring hover.

### 3.3 Shared components

Use Tailwind CSS, shadcn/ui, and Lucide React. Provide reusable buttons,
text inputs, selects, tables, pagination controls, dialogs, toasts, status
badges, and loading, empty, and error states. Give icon-only controls
accessible names. Keep form errors next to their fields.

Use test fixtures for states and controls that have no production screen
yet. Keep sample data and demo screens out of the production build.

### 3.4 API client

Use Fetch for same-origin requests with session cookies and TanStack Query
for server data. The shell makes no startup requests for identity or access.
Spring Boot owns OIDC, credentials, and authorization.

- Load the CSRF token on demand from `GET /api/v1/csrf` and use the returned
  header name and token for writes as defined in [002](002-authentication.md).
  Allow callers to refresh or discard the token when the session changes.
- Return successful payloads directly. Handle `204 No Content` without
  parsing JSON. Preserve the status, request ID, and `ApiError` when available.
- Support [003 pagination](003-access-management.md#61-lists) with zero-based
  pages, default size 10, and maximum size 100. Include caller-supplied scope,
  filters, and page parameters in query keys. Support invalidation after writes.

## 4. Failure Handling

- **401 and 403** — Return distinct errors to the caller. Leave redirects,
  access messages, and session cleanup to 005.
- **Network failure, 5xx, or invalid response** — Surface the failure and
  allow callers to retry reads. Never replay writes automatically.
- **CSRF token unavailable** — Block the write and report the failure.

## 5. Acceptance Criteria

### Application

- [ ] The documented commands start the frontend, type-check it, run the
      tests, and produce a production build.
- [ ] With the backend stopped and no cookies, Playwright opens and
      refreshes Home without a login redirect or a failed API request.
- [ ] A test backend behind the Vite proxy receives an API request and
      its response reaches the browser unchanged by the SPA fallback.
- [ ] Opening or refreshing an unknown application URL shows a working
      home link. Back and Forward restore the expected views.

### Responsive behavior

Use Playwright at 360 × 800 and 390 × 844 CSS pixels with touch enabled,
and at 1280 × 800 with a keyboard and pointer.

- [ ] On both phone sizes, users can open the drawer, select Home, and
      dismiss the drawer. On desktop the sidebar stays visible.
- [ ] With a long page title, a wide table, and a long error message,
      the document fits the viewport width. All table columns and page
      controls remain reachable.
- [ ] Users can complete a form, read a validation error, correct it,
      and reach dialog actions on each viewport.
- [ ] Keyboard users can navigate controls, dismiss overlays with Escape,
      and return to the trigger. Status remains clear without color.

### Components and API client

Use Vitest with controlled responses. No Keycloak account is required.

- [ ] Component tests cover loading, empty, success, and error states.
- [ ] Query tests cover pagination boundaries, separate cache entries for
      different scopes and filters, and invalidation after successful writes.
- [ ] Writes use the returned CSRF header and token. A discarded token is
      never reused. Failed token retrieval prevents the write.
- [ ] Request tests cover JSON success, 204, distinct 401 and 403 errors,
      request IDs, malformed responses, and recovery from failed reads.
      Failed writes are never submitted twice automatically.
