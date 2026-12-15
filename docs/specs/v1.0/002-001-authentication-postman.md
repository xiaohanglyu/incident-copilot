# 002-001 - Authentication Postman Tests

**Parent spec** [002 Authentication](002-authentication.md)

## Goal

Verify authentication against the running local backend. After one browser
sign-in, a developer can run all 11 cases in Postman and see which checks
failed without copying a CSRF token between requests.

## Requirements

- Use Postman Desktop Native Git in Local View. Keep the shared
  `Incident Copilot` collection in Collection V3 YAML format and the
  `Local` environment under `postman/`. Set `baseUrl` to `http://localhost:8080`.
- Group the cases below in the `002 Authentication` folder in execution
  order. Give each request and assertion a descriptive name.
- Document the [local setup](../../../README.md#run-it-locally) in the README,
  including opening the repository in Local View, signing in as `alice`
  through Keycloak, saving the backend's `SESSION` value in Postman Local
  Vault as `sessionId`, running the folder once, and clearing the secret.
  Use a fresh session for each run because case 10 signs the user out.

### Test Cases

| ID | Request | Session | Expected result |
|---|---|---|---|
| 01 | GET `/actuator/health` | None | 200 and `status = UP` |
| 02 | GET `/api/v1/me` | None | 401 `UNAUTHENTICATED` |
| 03 | GET `/api/v1/csrf` | None | 401 `UNAUTHENTICATED` |
| 04 | POST `/logout` | None | 401 `UNAUTHENTICATED` |
| 05 | GET `/api/v1/me` | Alice | 200 with exactly `id` (UUID), `displayName` (Alice Chen), and `email` (alice@example.com) |
| 06 | GET `/api/v1/csrf` | Alice | 200 with `headerName = X-CSRF-TOKEN` and a nonempty `token` |
| 07 | POST `/logout` without CSRF header | Alice | 403 `FORBIDDEN` |
| 08 | POST `/logout` with `X-CSRF-TOKEN: invalid` | Alice | 403 `FORBIDDEN` |
| 09 | GET `/api/v1/me` | Alice | 200 with the same local ID as case 05 |
| 10 | POST `/logout` with the header from 06 | Alice | 303, `SESSION` cookie cleared with `Max-Age=0`, and `Location` pointing to the configured Keycloak logout endpoint |
| 11 | GET `/api/v1/me` | Original cookie from 05 | 401 `UNAUTHENTICATED` |

### Shared Assertions

- Every response has a nonempty `X-Request-ID`.
- Successful profile and CSRF responses use JSON and `Cache-Control: no-store`.
- Each API error is JSON with the expected `code`, a nonempty `message`,
  and a `requestId` matching the response header.

## Constraints

- Run locally without importing or exporting JSON or pushing to Postman Cloud.
  Keep credentials, live cookies, tokens, and full logout URLs out of Git,
  saved examples, and script logs.
- Use `{{baseUrl}}` with No Auth. Disable the cookie jar and automatic
  redirects. Omit cookies on anonymous requests. For session cases send
  `Cookie: SESSION={{vault:sessionId}}`, including the replay in case 11.
- Capture the user ID from case 05 and the CSRF header name and token
  from case 06 in run-local variables. Use the captured ID in case 09
  and the valid CSRF header only in case 10.
- Verify the redirect to Keycloak in case 10. Completing provider logout
  in the browser is outside the collection's scope.

## Acceptance Criteria

- [ ] From a fresh checkout, a developer can follow the README and run
      all 11 cases in order with the desktop Collection Runner.
- [ ] All named assertions pass with a valid test session. A missing or
      empty session secret fails the run.
- [ ] Failed logout attempts preserve access. After successful logout,
      replaying the original cookie returns HTTP 401.
- [ ] Running the folder leaves no credentials or session material in
      tracked files.
