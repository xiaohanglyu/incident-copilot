# 002 - Authentication

## 1. Goal

Users sign in to Incident Copilot through their enterprise identity provider.
The backend identifies the current user and maintains a secure login session
across requests, backend instances, and backend restarts.

## 2. Technical Decisions

| Area | Decision |
|---|---|
| Identity provider | Keycloak |
| Protocol | OpenID Connect (OIDC) |
| Login flow | Authorization Code with PKCE (S256) |
| Architecture | Backend for Frontend (BFF) |
| Security | Spring Security |
| Session management | Spring Session |
| Session store | Redis |
| User store | PostgreSQL |
| User provisioning | Just-in-time (JIT) at sign-in |
| Default business role | None |
| Session idle timeout | 30 minutes, configurable |

## 3. Functional Requirements

### FR-01 Login

1. `GET /oauth2/authorization/keycloak` starts sign-in. Bind a fresh state
   value, nonce, and PKCE verifier to the initiating browser session.
2. Redirect the browser to Keycloak. Only Keycloak collects the password.
3. At `GET /login/oauth2/code/keycloak`, verify and consume the state.
   Exchange the authorization code on the backend using the PKCE verifier
   and the registered redirect URI.
4. Validate the ID token and JWT access token against trusted signing keys,
   allowed algorithms, the configured issuer, the expected audience for
   each token, and token validity times. Verify the ID token nonce and
   require both tokens to identify the same subject.
5. Complete FR-02 before establishing an authenticated session. Rotate the
   session ID and redirect to a fixed application path.

### FR-02 User Provisioning

- Identify an external user by the exact pair of issuer (`iss`) and
  subject (`sub`). Enforce a unique constraint on this pair in PostgreSQL.
- On first sign-in, create a local user with a stable UUID, display name,
  email, and no business roles. Concurrent first sign-ins must resolve
  to the same local user.
- On subsequent sign-ins, synchronize display name and email from the
  verified profile. Preserve the local ID and existing role assignments.
- Never merge accounts by email or assign business roles from token claims.
  Use the local user ID for incident ownership and audit records.

### FR-03 Session Management

- Store pending sign-in state and authenticated sessions in Redis through
  Spring Session. The browser receives an opaque session ID in a cookie.
- All backend instances share the session store. A valid session remains
  usable after a backend restart while its Redis record is intact.
- Authenticate subsequent requests using the session. Access token expiry
  alone does not end the session. This feature does not refresh tokens.
- Reset the idle timer on authenticated activity. At the configured idle
  limit, reject the session and require a new OIDC sign-in.
- Ending a login session preserves investigation history and ownership.

### FR-04 Current User

Any authenticated user, including one without business roles, can retrieve
their local profile through `GET /api/v1/me`. Resolve the user ID from the
session. The caller cannot select another user.

### FR-05 Endpoint Protection

- Require authentication for all business APIs by default. Allow anonymous
  access to the sign-in flow and `GET /actuator/health`. Preserve the
  health response contract from [001](001-backend-foundation.md).
- Return HTTP 401 for unauthenticated business API requests without
  redirecting to Keycloak. Ignore client-supplied identity headers.
- Apply the 001 JSON error contract to API failures, including security
  filter failures. Return `code`, `message`, and `requestId`. The ID must
  match the response's `X-Request-ID` header.
- Leave role and resource permission checks to [003 Access Management](003-access-management.md).

### FR-06 Logout

- Require an authenticated, CSRF-protected `POST /logout`.
- Invalidate the current Redis session and clear its cookie before
  initiating OIDC logout with Keycloak. Use a registered post-logout
  redirect URI. Keep the local session invalid even if the user cancels
  provider logout or Keycloak is unavailable.
- Reject the old session ID on every backend instance.

### FR-07 Local Development

- Extend Docker Compose to start Keycloak and Redis alongside PostgreSQL.
  Preconfigure a local realm, a confidential OIDC client, and a test user.
- Configure the issuer, client ID, client secret, expected access token
  audience, Redis connection, and idle timeout through environment variables.
- Document local startup, redirect URIs, login, profile lookup, and logout.
  Provide placeholders for credentials and keep real secrets out of Git.

## 4. Data Model

### 4.1 PostgreSQL — `users`

Create the table through Flyway migration `V2__create_users.sql`. Each row
represents one local user linked to one external identity.

| Column | PostgreSQL type | Constraint | Meaning |
|---|---|---|---|
| `id` | `UUID` | Primary key | Local identifier generated once on insert |
| `issuer` | `TEXT` | Not null | Exact validated OIDC `iss` |
| `subject` | `TEXT` | Not null | Exact validated OIDC `sub` |
| `display_name` | `VARCHAR(255)` | Nullable | OIDC `name` |
| `email` | `VARCHAR(320)` | Nullable, non-unique | OIDC `email` |
| `created_at` | `TIMESTAMPTZ` | Not null | First provisioning time |
| `updated_at` | `TIMESTAMPTZ` | Not null | Last change to the local profile |
| `last_login_at` | `TIMESTAMPTZ` | Not null | Most recent validated sign-in recorded in PostgreSQL |

Enforce `UNIQUE (issuer, subject)`. Reject missing or blank identity claims
before writing. The same subject under another issuer is a separate identity.

### 4.2 Provisioning and synchronization

1. After OIDC validation, use one PostgreSQL transaction with
   `INSERT ... ON CONFLICT (issuer, subject) DO UPDATE ... RETURNING id`.
   Use the returned ID even when another request inserted the row first.
2. On insert, initialize all three timestamps to the same instant. Store
   absent optional profile claims as SQL `NULL`.
3. On subsequent sign-ins, update only the profile claims supplied by the
   provider. Preserve previous values for omitted claims. Advance
   `updated_at` only when a profile value changes and record the latest
   sign-in in `last_login_at`. Preserve `id` and `created_at`.
4. Commit before publishing the authenticated session to Redis. If the
   Redis write fails, the user row remains committed. A retry reuses it.

### 4.3 Redis — Spring Session

Before login completes, the session holds the pending OIDC transaction.
After login, the Spring Security context identifies the local user by
`users.id`. Spring Session also maintains CSRF state and idle expiry.
Multiple sessions can reference the same user. Expiry or logout removes
access through that session without deleting the PostgreSQL row.

## 5. API Contract

### 5.1 Endpoints

All responses include `X-Request-ID`. Both profile and CSRF responses use
`Content-Type: application/json` and `Cache-Control: no-store`.

| Request | Required input | Success |
|---|---|---|
| `GET /oauth2/authorization/keycloak` | No authentication required | 302 to Keycloak with the authorization request |
| `GET /login/oauth2/code/keycloak` | Pending session cookie and query parameters `code`, `state` | 302 to the configured application path with a rotated session cookie |
| `GET /api/v1/me` | Authenticated session cookie | 200 with the local profile |
| `GET /api/v1/csrf` | Authenticated session cookie | 200 with the CSRF header name and token |
| `POST /logout` | Authenticated session cookie and CSRF token, no business payload | 303 to Keycloak's logout endpoint with a cookie deletion header |
| `GET /actuator/health` | No authentication required | 200 when healthy, 503 when PostgreSQL is unreachable, as defined in 001 |

If Keycloak returns `error` and `state` instead of a code, validate the
state and discard the pending transaction. Redirect failed or cancelled
sign-ins to a fixed sign-in error page with a retry option. Do not include
provider error details in the redirect.

### 5.2 Current user — `GET /api/v1/me`

Return exactly three keys. Map `users.id` to a UUID string, `display_name`
to `displayName`, and `email` to `email`. Return JSON `null` for missing
profile values. Exclude identity provider claims, roles, and tokens.

```json
{
  "id": "550e8400-e29b-41d4-a716-446655440000",
  "displayName": "Alice Chen",
  "email": "alice@example.com"
}
```

### 5.3 CSRF — `GET /api/v1/csrf`

```json
{
  "headerName": "X-CSRF-TOKEN",
  "token": "<csrf-token>"
}
```

After each sign-in, fetch a fresh token. Send its value using the returned
header name on authenticated writes. For a browser form that follows the
logout redirect, submit the same token as the `_csrf` form parameter.

```http
POST /logout HTTP/1.1
Cookie: SESSION=<session-id>
Content-Type: application/x-www-form-urlencoded

_csrf=<url-encoded-csrf-token>
```

### 5.4 API errors

Protected APIs and logout return the [001 ApiError](001-backend-foundation.md)
body on failure. For example, an expired session produces HTTP 401.

```json
{
  "code": "UNAUTHENTICATED",
  "message": "Sign in to continue.",
  "requestId": "cb224ffd-212f-4a08-93e7-090fa6a69e0b"
}
```

## 6. Security Requirements

- Enable CSRF protection for state-changing requests, including logout.
  After sign-in, the frontend obtains the CSRF token and header name from
  authenticated `GET /api/v1/csrf` with `Cache-Control: no-store`.
- Set `HttpOnly` and `SameSite=Lax` on the session cookie. Require HTTPS
  and `Secure` in production.
- Keep OIDC tokens on the backend. Never expose them to frontend code,
  browser storage, or redirect URLs. Never store user passwords in Incident
  Copilot or log passwords, tokens, authorization codes, or session IDs.
- Restrict Redis access to trusted services. Never fall back to an
  in-memory session or anonymous access when a dependency fails.

### Failure Handling

| Scenario | Expected behavior |
|---|---|
| Cancelled login, replayed callback, invalid state, nonce, or token | Discard the pending sign-in and offer a retry. Create no authenticated session. |
| Keycloak unavailable | New sign-ins fail. Existing valid Redis sessions continue to work. |
| PostgreSQL provisioning or profile synchronization fails | Fail sign-in without establishing an authenticated session. |
| Redis unavailable | Return HTTP 503 with `AUTHENTICATION_UNAVAILABLE` for requests requiring session access. Never report successful invalidation if the session could not be removed. |
| Missing, expired, or invalid session on a protected API | Return HTTP 401 with `UNAUTHENTICATED`. |
| Authenticated write with missing or invalid CSRF token | Return HTTP 403 with `FORBIDDEN` and leave state unchanged. |

## 7. Out of Scope

- Role and resource authorization (003).
- User administration and role assignments (003).
- Password management and MFA configuration.
- Multiple identity providers and SCIM synchronization.
- Bearer token authentication for business APIs.

## 8. Acceptance Criteria

- [ ] Docker Compose starts Keycloak and Redis with the documented local
      configuration. The test user can sign in and receives a new session ID.
- [ ] A replayed callback, mismatched state or nonce, invalid signature,
      wrong issuer or audience, or expired token prevents sign-in.
- [ ] First sign-in creates one local user without business roles. Repeated
      and concurrent sign-ins for the same identity return the same user ID.
- [ ] A changed name or email appears in `GET /api/v1/me` after sign-in.
      Two subjects sharing an email remain separate users.
- [ ] A user without roles can retrieve exactly `id`, `displayName`, and
      `email`. A failed provisioning transaction grants no session.
- [ ] Anonymous business API requests return HTTP 401 in the 001 error
      format. Anonymous health checks remain available.
- [ ] A session established on one instance works on another and survives
      a backend restart without a new sign-in.
- [ ] With the default timeout, an authenticated request at 29 minutes of
      inactivity resets the timer. After 30 uninterrupted idle minutes,
      the next request returns HTTP 401. A configured override takes effect.
- [ ] An active session survives access token expiry and a Keycloak outage.
      A Redis outage returns HTTP 503 and blocks protected operations.
- [ ] Missing or invalid CSRF tokens block authenticated writes, including
      logout. A valid token permits logout.
- [ ] Logout clears the cookie and initiates Keycloak logout. All instances
      reject the old cookie even if provider logout fails.
- [ ] Production cookies carry the required flags. OIDC tokens never reach
      frontend code, and logs contain no credentials or session identifiers.
- [ ] `mvn verify` runs authentication tests with isolated PostgreSQL and
      Redis instances and a test OIDC provider, independent of local Compose.

## References

- [MVP overview](overview.md) and [Backend Foundation](001-backend-foundation.md)
- [OpenID Connect authorization code flow](https://openid.net/specs/openid-connect-core-1_0.html#CodeFlowAuth)
- [OpenID Connect RP-Initiated Logout](https://openid.net/specs/openid-connect-rpinitiated-1_0.html)
- [OAuth security best practices](https://www.rfc-editor.org/rfc/rfc9700.html)
