# Testing

## General rules

- Choose tests by the behavior at risk. Keep feature scenarios and acceptance criteria
  in the [feature specs](specs/v1.0/overview.md).
- Unit test every business logic branch, including success, failure, edge cases, and boundary values.
- Add or update regression tests for bug fixes.
- Use descriptive names and Arrange-Act-Assert. Test observable behavior through public interfaces only.
- Run relevant tests after changes. Report skipped or blocked checks separately.
- Never modify tests solely to make them pass.

## Backend

| Test type | When to use it |
|---|---|
| Unit (`*Test`) | Check business rules in isolation. |
| Integration (`*IT`) | Check persistence, authentication, and external interactions with Testcontainers. |
| [Postman](../postman/README.md) | For API changes, update the [shared collection](../postman/collections/Incident%20Copilot) to verify success and failure responses, including status, headers, and body as applicable. |

Use `PostgresImages.current()` to match the PostgreSQL version in Compose.
Only upgrade checks need a second PostgreSQL version as the source.

## Frontend

| Test type | When to use it |
|---|---|
| Vitest | Test logic, user interactions, and loading, empty, success, and error states. |
| [Playwright with controlled backends](../frontend/e2e/) | Check routing, responsive layouts, delays, and failures without Spring Boot. |

## Full-stack E2E

Use Playwright in [e2e-live](../frontend/e2e-live/) for critical workflows
that cross the browser, Spring Boot, Keycloak, Redis, and PostgreSQL.
Run the relevant live scenarios after integrating frontend and backend changes.

- Sign in through Keycloak. Use a separate browser context for each user.
  Keep session cookies and CSRF tokens within their own context.
- Prepare prerequisites through authenticated APIs when useful. Perform
  the action under test in the UI. Use real application responses. A test
  may delay a request to reproduce a race, then forward it to the backend.
- Verify persisted changes after a reload or from another user's session.
  For access restrictions, check both the UI and server enforcement.
- Run mutating scenarios against isolated test data. Give each run unique
  records, restore shared account state, and keep tests independent of order.
  Never reset a developer's database or volumes as part of a test run.
- Use the [004 viewports](specs/v1.0/004-frontend-foundation.md#responsive-behavior)
  for phone and desktop coverage. Wait for observable state changes instead
  of fixed sleeps.

## Running tests

Run these commands from the repository root. For frontend checks, use Node.js 22.22+
with npm. Install frontend dependencies
with `npm --prefix frontend ci` and Chromium with
`(cd frontend && npx playwright install chromium)` before browser tests.

| Check | Command | Prerequisites |
|---|---|---|
| Backend unit and integration | `mvn -f backend/pom.xml verify` | JDK 25, Maven 3.9+, Docker |
| Frontend types | `npm --prefix frontend run typecheck` | Frontend dependencies |
| Vitest | `npm --prefix frontend test` | Frontend dependencies |
| Frontend build | `npm --prefix frontend run build` | Frontend dependencies |
| Controlled Playwright | `npm --prefix frontend run test:e2e` | Chromium and free ports 5174, 5175, 18091 |
| Full-stack Playwright | `npm --prefix frontend run test:live` | Chromium, backend prerequisites, Docker Compose, and free port 5173 |

The [live suite](../frontend/README.md#tests-against-the-real-stack) creates isolated
services with fresh credentials and removes them after the run. A failed or skipped
test fails the run.

To watch the desktop run, use
`npm --prefix frontend run test:live -- --project=desktop-1280 --headed`.
Both Playwright suites retain local failure traces. Treat them as sensitive because
they can contain credentials, cookies, and response data.

## Continuous integration

The [CI workflow](../.github/workflows/ci.yml) runs on pull requests and pushes to `main`.

| Job | Checks |
|---|---|
| `backend` | Maven verification |
| `frontend` | Type checking, Vitest, production build, and controlled Playwright tests |
| `live` | Full-stack Playwright tests with trace recording disabled |

Run Postman checks separately.
