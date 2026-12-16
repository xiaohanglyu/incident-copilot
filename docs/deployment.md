# Deployment and operations

| Environment | Current setup |
|---|---|
| Local | Spring Boot and the Vite development server on the host, PostgreSQL, Redis and Keycloak in Docker Compose |
| Automated tests and CI | Maven with isolated Testcontainers dependencies; Vitest and Playwright for the frontend |
| Shared test and production | Hosting, release automation, backups and rollback procedures are TBD |

The [frontend](../frontend/README.md) and the backend run separately. In
development, Vite forwards backend paths to Spring Boot so the browser sees
one origin. See the [architecture](architecture.md) for the browser integration.

## Local development

Use JDK 25, Maven 3.9+, Node.js 22.22+ and Docker with Compose. Start at the repository root.
Keep local secrets in the ignored root `.env`.

```bash
cp -n .env.example .env
```

Replace the placeholders for `DB_PASSWORD`, `REDIS_PASSWORD`,
`OIDC_CLIENT_SECRET`, `KEYCLOAK_ADMIN_PASSWORD` and `KEYCLOAK_TEST_USER_PASSWORD`.
Keep existing values for an initialized environment. The
[local profile](../backend/src/main/resources/application-local.yml) reads
`../.env` from `backend/`. Exported shell variables take precedence.

```bash
docker compose config --quiet
docker compose up -d
docker compose ps
```

| Component | Default host port | Configuration and storage |
|---|---|---|
| PostgreSQL 18.7 | 5432 | `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USERNAME`, `DB_PASSWORD`. The named volume `postgres-data-18`, mounted at `/var/lib/postgresql`, holds application data. Coming from 17.2, follow the [upgrade](database.md#upgrade-from-postgresql-172) before starting the backend. |
| Redis 8.4.4 | 6379 | `REDIS_HOST`, `REDIS_PORT`, `REDIS_PASSWORD`. Published on loopback. Session persistence across container replacement is not guaranteed. |
| Keycloak 26.8.2 | 8180 | `KEYCLOAK_PORT`. Development mode imports the [realm](../keycloak/incident-copilot-realm.json) when first created. |
| Spring Boot | 8080 | `SERVER_PORT`. Runs on the host and applies [Flyway migrations](database.md#schema-changes) at startup. |
| Vite development server | 5173 | `BACKEND_URL`, default `http://localhost:8080`. Runs on the host from `frontend/`. The port is fixed. |

Wait for PostgreSQL and Redis to report healthy. Check Keycloak separately
because [Compose](../compose.yaml) has no health check for it. Commands below
use the default ports.

```bash
curl -fsS http://localhost:8180/realms/incident-copilot/.well-known/openid-configuration >/dev/null
cd backend
SPRING_PROFILES_ACTIVE=local mvn spring-boot:run
```

For IntelliJ, use the same `backend/` working directory and activate `local`.
This profile enables debug logging, detailed health responses and session
cookies over plain HTTP. Keep it local.

Start the frontend in another terminal. It needs no backend to open, and
needs the backend only for proxied requests.

```bash
cd frontend
npm ci
npm run dev
```

If you change `KEYCLOAK_PORT`, update `OIDC_ISSUER_URI` to match the realm URL.
If you change `SERVER_PORT`, check the client's callback and logout URLs,
and start Vite with `BACKEND_URL` set to match.
Compose supplies the port at realm creation. Existing realms keep imported
settings until updated.

## Verify the running stack

From a second terminal, run these checks without a session cookie.

```bash
curl -i http://localhost:8080/actuator/health
curl -i http://localhost:8080/api/v1/me
```

1. Health should return `200`, status `UP` and an `X-Request-ID` header.
   It checks PostgreSQL. Redis and the identity provider require separate checks.
2. The anonymous profile request should return `401 UNAUTHENTICATED`.
3. Run `curl -i http://localhost:5173/api/v1/me`. It should return the same `401`
   JSON as step 2, which shows the Vite proxy reaches Spring Boot.
4. Open http://localhost:5173 and sign in as `alice` or `bob` with
   `KEYCLOAK_TEST_USER_PASSWORD`. You should come back to the app's Home page with
   your name on it. This exercises Keycloak, Redis and PostgreSQL together.
   If Keycloak says `Invalid parameter: redirect_uri`, the container is older than
   the realm file. Recreate it: `docker compose rm -sf keycloak && docker compose up -d keycloak`.

The [example environment](../.env.example) selects Alice's subject for
`BOOTSTRAP_ADMIN_SUBJECT`. On a fresh database, sign in as Alice before
running the [Postman access checks](../README.md#test-with-postman).
Changing the subject after bootstrap completes does not grant another admin.

Stop Maven and Vite with Ctrl+C. From the repository root, use `docker compose stop`
to keep the containers or `docker compose down` to remove them while retaining
the PostgreSQL named volume.

## Troubleshooting

| Symptom | Check |
|---|---|
| Flyway reports SQL state `28P01` | Compare the backend's effective host, port, database and username with Compose. Check shell overrides and the IDE working directory. An existing volume retains its original database password when `.env` changes. Restore matching credentials or arrange a password rotation. Preserve the volume. |
| Health returns `503 DOWN` | Check `docker compose ps`, PostgreSQL logs and datasource connectivity. |
| Health is up but session requests return `503 AUTHENTICATION_UNAVAILABLE` | Check Redis health and connection settings. Run `docker compose exec redis redis-cli ping` and expect `PONG`. |
| `npm run dev` reports port 5173 in use | Another Vite server is running. Stop it, or check `lsof -iTCP:5173 -sTCP:LISTEN`. |
| The frontend opens but `/api` requests return 500 or 502 | The backend is not running, or `BACKEND_URL` points to the wrong port. |
| Sign-in fails or redirects incorrectly | Check the realm endpoint, issuer, client secret and registered browser URLs. A realm file edit does not update an existing realm automatically. |

## Automated tests and CI

From the repository root run `mvn -f backend/pom.xml verify`. Docker must be
available. Integration tests create their own dependencies and can run with
Compose stopped.

For the frontend, run `npm run typecheck`, `npm test`, `npm run test:e2e` and
`npm run build` in `frontend/`. Run `npx playwright install chromium` once first.
Playwright starts its own servers on ports 5174, 5175 and 18091 and needs no
backend.

[CI](../.github/workflows/ci.yml) runs both on pull requests and pushes to
`main`. It uploads the JaCoCo report, and Playwright results when browser tests
fail. It does not deploy.

## Preparing a deployment

The following checks reflect current [application settings](../backend/src/main/resources/application.yml).
A production deployment target has yet to be selected.

- Use HTTPS, keep secure session cookies enabled and leave health details hidden.
  Serve the frontend and backend routes under one origin. `npm run build`
  writes static files to `frontend/dist/`. How they are hosted is TBD. The host
  must send backend paths to Spring Boot and other paths to `index.html`.
- Supply database and shared Redis connection settings and secrets through the
  deployment environment. Check [configuration](../README.md#configuration)
  for pool sizes, timeouts and redirect settings.
- Configure the [OIDC provider](../README.md#use-another-oidc-provider) explicitly.
  Register the public callback `/login/oauth2/code/{registrationId}` and logout
  redirect. Check the access token audience and the intended bootstrap subject.
- When changing issuer, invalidate existing sessions before enabling the new
  issuer and plan identity migration. Matching emails do not carry roles over.
- Before release, verify the database backup and restore plan and review pending
  migrations for compatibility with the previous application version. Rolling back
  the application leaves applied migrations in place.
- After release, repeat the health, anonymous profile and sign-in checks using
  the deployed URLs and an approved test identity. Local test users belong only
  to the development realm.
