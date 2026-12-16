# Testing

Choose tests by the behavior that can break. Keep feature-specific scenarios
and acceptance criteria in the [feature specs](specs/v1.0/overview.md).

## General rules

- Unit test every business logic branch, including success, failure, edge
  cases, and boundary values. Add or update regression tests for bug fixes.
- Use descriptive test names and Arrange-Act-Assert. Verify observable
  behavior through public interfaces. Do not test private methods directly.
- Run the relevant tests after changes. Never modify tests solely to make
  them pass. Report skipped or blocked checks separately from passing tests.

## Backend

- Use unit tests (`*Test`) for business rules and integration tests (`*IT`)
  for database and external interactions. Testcontainers starts PostgreSQL,
  Redis, and Keycloak for the backend suite.
- Start PostgreSQL with `PostgresImages.current()`, the 18.7 that Compose runs.
  Only the upgrade test, `PostgresUpgradeIT`, also starts 17.2 as its source.
- For API changes, update the [shared Postman collection](../postman/collections/Incident%20Copilot)
  with the main success and failure cases. Assert status codes and relevant
  headers or response bodies. Follow the [Postman setup](../README.md#test-with-postman)
  for credentials, prerequisites, and request order.

## Frontend

- Use Vitest for unit and component tests. Cover user interactions and
  loading, empty, success, and error states.
- Use Playwright in [e2e](../frontend/e2e/) for routing, responsive layouts,
  and controlled conditions such as an unavailable backend, delayed responses,
  or ambiguous lookup results. Keep this suite runnable without Spring Boot.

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

Run these commands from the repository root. Install frontend dependencies
with `npm --prefix frontend ci` and Chromium with
`(cd frontend && npx playwright install chromium)` before browser tests.

| Check | Command | Prerequisites |
|---|---|---|
| Backend unit and integration | `mvn -f backend/pom.xml verify` | Docker. Compose can be stopped. |
| Frontend types | `npm --prefix frontend run typecheck` | Frontend dependencies |
| Vitest | `npm --prefix frontend test` | Frontend dependencies |
| Playwright with controlled backends | `npm --prefix frontend run test:e2e` | Chromium |
| Playwright with real services | `npm --prefix frontend run test:live` | Chromium and the live setup below |

`npm run test:live` needs Docker, Java, and Maven, and a free port 5173. It
starts isolated services with fresh credentials, runs every scenario on the
three viewports, and removes the services at the end. It fails when a test
fails or is skipped. See [the live suite](../frontend/README.md#tests-against-the-real-stack).

To watch a single desktop run, use
`npm --prefix frontend run test:live -- --project=desktop-1280 --headed`.
Both Playwright configurations retain traces on failure. Treat traces as
sensitive because they can contain credentials, cookies, and response data.

## Continuous integration

The [CI workflow](../.github/workflows/ci.yml) runs on pull requests and pushes
to main. The `backend` job runs Maven verification. The `frontend` job runs type
checking, Vitest, the build, and the controlled Playwright suite. The separate
`live` job runs `npm run test:live`. It uploads no traces or logs, because they
can contain credentials and session data. Postman checks run separately.
