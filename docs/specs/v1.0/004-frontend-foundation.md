# 004 - Frontend Foundation

## 1. Goal

Give engineers a shared application shell that works on phones and desktops.
A user with an existing session can open the app, refresh the page, and see
their account in the workspace. A signed-out user sees a clear signed-out
state. Later features can add screens without implementing session handling,
navigation, or responsive layouts again.

## 2. Scope

Build the application in `frontend/` using the
[frontend architecture](../../architecture.md#frontend). Reuse the existing
[authentication](002-authentication.md) and [access management](003-access-management.md)
contracts. Keep the backend runnable on its own.

- **004** delivers the shell, routing, shared components, session and API
  handling, local development setup, and automated tests.
- **005** adds sign-in and sign-out controls, the Keycloak round trip,
  project switching, role-specific navigation, and administration screens.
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
active controls. Keep the current page and account identifiable on both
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

### 3.4 Session and access

1. On initial load, request `GET /api/v1/me` using the same-origin session
   cookie. Show a loading state until the session is known.
2. For an authenticated user, show the display name, falling back to
   email and then user ID when fields are missing. Load
   `/api/v1/me/roles` and `/api/v1/me/permissions`. Read all pages before
   treating the grant set as complete. A user with no grants remains
   signed in and sees a no-access state.
3. Preserve each grant's scope and project ID. Apply global grants and
   grants for the current project only. The backend enforces authorization.
4. On logout or session expiry, cancel pending user requests and clear
   profile, grants, CSRF token, and user-scoped query data. Ignore late
   responses from the previous session.

Spring Boot owns OIDC and provider credentials. Never expose OIDC tokens
or provider secrets to browser code.

### 3.5 API requests

Use Fetch for same-origin requests and TanStack Query for server data.
Include user identity and, where applicable, project ID, filters, and page
in query keys. Refresh affected queries after successful writes.

- Use zero-based pagination with a default size of 10 and a maximum of 100.
- Fetch a fresh token from `GET /api/v1/csrf` after sign-in. Use the returned
  header name and token for API writes. Support the `_csrf` form parameter
  for the browser logout redirect described in 002.
- Return successful payloads directly. Handle `204 No Content` without
  parsing JSON. Read `ApiError` on failure and retain the request ID for
  troubleshooting.

## 4. Failure Handling

- **401** — Show the signed-out state on first load. If a known session
  expires, clear its data and explain that the user must sign in again.
- **403** — Show the denial, hide affected protected content, and preserve
  the session. Never replay a rejected write automatically.
- **Network failure, 5xx, or invalid response** — Show a recoverable error.
  Offer retry for reads. Do not interpret a failed grant lookup as an empty
  grant set or expose protected controls while access is unknown.
- **CSRF token unavailable** — Block the write and let the user retry
  token retrieval.

## 5. Acceptance Criteria

### Application

- [ ] The documented commands start the frontend, type-check it, run the
      tests, and produce a production build.
- [ ] With the local backend running, a same-origin request to `/api/v1/me`
      reaches Spring Boot. An anonymous request returns the backend's 401.
- [ ] Opening or refreshing an unknown application URL shows a working
      home link. Back and Forward restore the expected views.

### Responsive behavior

Use Playwright at 360 × 800 and 390 × 844 CSS pixels with touch enabled,
and at 1280 × 800 with a keyboard and pointer.

- [ ] On both phone sizes, users can open the drawer, select Home, and
      dismiss the drawer. On desktop the sidebar stays visible.
- [ ] With a long account name, a wide table, and a long error message,
      the document fits the viewport width. All table columns and page
      controls remain reachable.
- [ ] Users can complete a form, read a validation error, correct it,
      and reach dialog actions on each viewport.
- [ ] Keyboard users can navigate controls, dismiss overlays with Escape,
      and return to the trigger. Status remains clear without color.

### Session and API behavior

- [ ] Playwright covers an authenticated refresh, an account with no grants,
      a 403 denial, and a session expiring while a request is pending.
      Controlled responses may supply these states until 005.
- [ ] A grant on page two is available in its project only. A failed page
      fetch shows a retry option without granting access.
- [ ] After logout or expiry, a delayed response cannot restore the old
      account's data, even after another user signs in.
- [ ] Vitest covers missing profile fields, loading, empty, success, and
      error states, pagination
      boundaries, query isolation, and cache refresh after writes.
- [ ] Request tests verify CSRF handling, blocked writes without a token,
      204 responses, API errors, and recovery from failed reads. Failed
      writes are never submitted twice automatically.
