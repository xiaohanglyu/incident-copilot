# incident-copilot

AI-assisted incident investigation platform. See [docs/product.md](docs/product.md) for
what it does and [docs/specs/v1.0/overview.md](docs/specs/v1.0/overview.md) for the MVP scope.

## Prerequisites

- JDK 25
- Maven 3.9 or newer
- Docker, for PostgreSQL, Redis, Keycloak, and the integration tests

## Run it locally

Compose runs PostgreSQL, Redis (login sessions), and Keycloak (sign-in). The backend
runs on your machine with Maven, so a code change needs no image rebuild.

```bash
cp .env.example .env          # then fill in every password and secret placeholder
docker compose up -d          # PostgreSQL :5432, Redis :6379, Keycloak :8180

SPRING_PROFILES_ACTIVE=local mvn spring-boot:run   # reads .env on its own
```

Check that it is up:

```bash
curl -i http://localhost:8080/actuator/health
```

You should get `200` with `"status":"UP"`, and an `X-Request-ID` header. Stop PostgreSQL
(`docker compose stop postgres`) and the same call returns `503` with `"status":"DOWN"`.

### Sign in

Keycloak imports the `incident-copilot` realm from `keycloak/incident-copilot-realm.json`
on first start. It holds a confidential client `incident-copilot` and a test user `alice`
whose password is `KEYCLOAK_TEST_USER_PASSWORD` from `.env`. The realm file has
placeholders only; Compose fills them in from `.env`.

1. Open http://localhost:8080/oauth2/authorization/keycloak and sign in as `alice`.
2. With the `local` profile you land on `/api/v1/me`, which shows your local profile:

   ```json
   { "id": "550e8400-…", "displayName": "Alice Chen", "email": "alice@example.com" }
   ```

   Without the profile you land on `/`, which is where the frontend will live.

The client registers these URIs with Keycloak. Change them in Compose if you change
`SERVER_PORT`:

- redirect URI: `http://localhost:8080/login/oauth2/code/keycloak`
- post-logout redirect URI: `http://localhost:8080/signed-out.html`

Keycloak's admin console is at http://localhost:8180 (user `admin`, password
`KEYCLOAK_ADMIN_PASSWORD`).

### Log out

Logout is a `POST` that needs the CSRF token from the session. In the browser's dev
tools, copy the `SESSION` cookie, then:

```bash
curl -s -b "SESSION=<cookie>" http://localhost:8080/api/v1/csrf
# {"headerName":"X-CSRF-TOKEN","token":"<token>"}

curl -i -b "SESSION=<cookie>" -H "X-CSRF-TOKEN: <token>" -X POST http://localhost:8080/logout
```

You get `303` with a `Location` on Keycloak's logout endpoint and a header that deletes
the cookie. The session is already gone at that point; open the `Location` in the
browser to end the Keycloak session too.

### Test with Postman

The shared `Incident Copilot` collection and the `Local` environment live in `postman/`,
as Postman v3 YAML. You need the Postman desktop app; nothing is imported, exported, or
pushed to Postman Cloud.

1. In Postman, open this repository folder in **Local View** (Native Git). The collection
   and environment show up on their own. Pick the `Local` environment; it sets `baseUrl`
   to `http://localhost:8080`.
2. Start the stack and the backend as above, then sign in as `alice` in the browser:
   http://localhost:8080/oauth2/authorization/keycloak.
3. In the browser's dev tools, copy the `SESSION` cookie value for `localhost:8080`.
4. In Postman, open **Vault** and add a secret named `sessionId` with that value. The
   vault stays on your machine; never paste the value into a request, the environment,
   or any file in the repository.
5. Run the `002 Authentication` folder once with the Collection Runner, in order.
   All 11 cases should pass.
6. Delete the `sessionId` secret from the vault.

Case 10 signs Alice out, so the cookie is dead after a run. For another run, sign in
again and save the new `SESSION` value first. If the secret is missing, empty, or stale,
case 05 fails with `401`.

The requests turn off Postman's cookie jar and redirects, so the only cookie sent is the
one from the vault, and case 10 sees the `303` itself instead of following it to
Keycloak.

### Stop

Shut everything down with `docker compose down`. The database volume survives, so the
migration history is still there next time.

## Configuration

Shared settings live in `src/main/resources/application.yml`; the `local` profile adds
`application-local.yml` on top. The app reads `.env` from the working directory, so a
run from the IDE needs no extra setup, and a real environment variable still wins.
`.env.example` lists the values you normally set:

- `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USERNAME`, `DB_PASSWORD` — database connection.
  Compose creates the database from the same values.
- `DB_POOL_MAX_SIZE`, `DB_POOL_MIN_IDLE`, `DB_POOL_CONNECTION_TIMEOUT_MS` — connection pool.
- `SERVER_PORT` — HTTP port, 8080 by default.
- `REDIS_HOST`, `REDIS_PORT`, `REDIS_PASSWORD` — the session store. Compose sets
  Redis's password from the same value.
- `SESSION_IDLE_TIMEOUT` — how long a session may sit idle, `30m` by default.
- `SESSION_COOKIE_SECURE` — `true` by default, so the cookie only travels over HTTPS.
  The `local` profile turns it off.
- `OIDC_ISSUER_URI` — the Keycloak realm, `http://localhost:8180/realms/incident-copilot`
  by default.
- `OIDC_CLIENT_ID`, `OIDC_CLIENT_SECRET` — the confidential client. Compose gives
  Keycloak the same secret.
- `OIDC_ACCESS_TOKEN_AUDIENCE` — the `aud` the access token must carry,
  `incident-copilot` by default.
- `AUTH_POST_LOGIN_URI`, `AUTH_SIGN_IN_ERROR_URI`, `AUTH_POST_LOGOUT_REDIRECT_URI` —
  where the browser goes after sign-in, a failed sign-in, and logout.
- `KEYCLOAK_ADMIN_PASSWORD`, `KEYCLOAK_TEST_USER_PASSWORD` — used by Compose only.
- `SPRING_PROFILES_ACTIVE=local` — turns on debug logging and full health details, sends
  you to `/api/v1/me` after sign-in, and allows the session cookie over plain HTTP.
  Keep it off anywhere that is not your machine.

Credentials never go in a committed file: they belong in the git-ignored `.env`.

## Authentication

Users sign in through Keycloak with OIDC (authorization code with PKCE). The backend
keeps the tokens; the browser only gets an opaque `SESSION` cookie, stored in Redis, so
a session works on every instance and survives a restart.

- Every endpoint needs a session except `GET /actuator/health` and the sign-in flow.
  Without one you get `401` with `"code": "UNAUTHENTICATED"`, never a redirect.
- Writes, logout included, need the CSRF token from `GET /api/v1/csrf`. Without it you
  get `403` with `"code": "FORBIDDEN"`.
- If Redis is down, requests that need a session get `503` with
  `"code": "AUTHENTICATION_UNAVAILABLE"`. Health still reports PostgreSQL only.
- The first sign-in creates a local user in `users`, keyed by the token's issuer and
  subject, never by email. Later sign-ins refresh the name and email.

## Database migrations

Migrations are SQL files in `src/main/resources/db/migration`, named `V<n>__<name>.sql`.
Startup validates the history and applies anything pending; if validation or a migration
fails, the application does not start.

Never edit a migration that has been applied. Flyway compares checksums and refuses to
start when a file has changed. Add a new `V<n>__` file instead.

## Errors and request identifiers

Every request gets a unique identifier, returned in the `X-Request-ID` header on both
successes and failures and included in every log line written while handling it.

Errors come back in one shape:

```json
{
  "code": "VALIDATION_FAILED",
  "message": "Request validation failed.",
  "requestId": "c3f1a0a4-6a4e-4f1a-9f5a-0f7c0a2b4e11",
  "fieldErrors": [{ "field": "title", "message": "must not be blank" }]
}
```

`fieldErrors` appears only when a field failed validation. Invalid input returns 400 and
an unexpected failure returns 500 with a generic message — exception types, messages,
and stack traces stay in the logs, where the request identifier connects them to the
response.

## Tests

```bash
mvn verify
```

Unit tests (`*Test`) and integration tests (`*IT`) both run. The integration tests start
their own PostgreSQL, Redis, and Keycloak with Testcontainers, so they need Docker but
not Compose — `mvn verify` passes with `docker compose down`. The sign-in tests use the
same realm file as Compose. Coverage lands in `target/site/jacoco`.

Endpoints used only to exercise validation and error handling live in the test sources
(`TestSupportController`) and are never packaged.

## License

[Apache License 2.0](LICENSE)
