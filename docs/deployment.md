# Deployment and operations

## Local development

Use JDK 25, Maven 3.9+, Node.js 22.22+ with npm, and Docker with Compose.
Start each terminal in the repository root. Commands use the default ports.

**1. Configure the environment.** Copy the [example](../.env.example) without overwriting an existing `.env`.

```bash
cp -n .env.example .env
```

Replace all password and secret placeholders in `.env`. Keep existing credentials
for initialized services. Exported variables take precedence.
Set `MCP_CREDENTIAL_ENCRYPTION_KEY` to the output of `openssl rand -base64 32`.

| Service | Local port | Settings |
|---|---|---|
| PostgreSQL | 5432 | `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USERNAME`, `DB_PASSWORD` |
| Redis | 6379 | `REDIS_HOST`, `REDIS_PORT`, `REDIS_PASSWORD` |
| Keycloak | 8180 | `KEYCLOAK_ADMIN_PASSWORD`, `KEYCLOAK_TEST_USER_PASSWORD`, `OIDC_CLIENT_SECRET`. If `KEYCLOAK_PORT` changes, update `OIDC_ISSUER_URI` to match. |
| Spring Boot | 8080 | `SERVER_PORT`. If it changes, update the registered callback and logout URLs. |
| Vite | 5173 (fixed) | Set `BACKEND_URL` in the frontend terminal if the backend differs from `http://localhost:8080`. |

**2. Start [local services](../compose.yaml) in terminal 1.**

```bash
docker compose config --quiet
docker compose up -d
docker compose ps
```

Wait for PostgreSQL and Redis to report `healthy`. Keycloak is ready when
its realm discovery endpoint returns HTTP 200.

```bash
curl -fsS -o /dev/null -w '%{http_code}\n' http://localhost:8180/realms/incident-copilot/.well-known/openid-configuration
```

**3. Start Spring Boot in terminal 1.** The [local profile](../backend/src/main/resources/application-local.yml)
reads `../.env` from `backend/` and enables debug logging, detailed health responses, and HTTP cookies.

```bash
cd backend
SPRING_PROFILES_ACTIVE=local mvn spring-boot:run
```

**4. Start Vite in terminal 2.**

```bash
cd frontend
npm ci
npm run dev
```

## Verify the running stack

Run these checks in a third terminal without a session cookie.

```bash
curl -i http://localhost:8080/actuator/health
curl -i http://localhost:8080/api/v1/me
curl -i http://localhost:5173/api/v1/me
```

| Check | Expected result |
|---|---|
| Backend health | HTTP 200, status `UP`, and an `X-Request-ID` header. This checks PostgreSQL only. |
| Anonymous profile | HTTP 401 with `UNAUTHENTICATED` on both ports confirms that Vite forwards API requests. |
| Browser sign-in | Open [the app](http://localhost:5173) and sign in as `alice` with `KEYCLOAK_TEST_USER_PASSWORD`. The home page shows Alice Chen. |

On a fresh database, the example `BOOTSTRAP_ADMIN_SUBJECT` grants Alice admin access
on first sign-in. Complete this step before [Postman access checks](../postman/README.md).
Changing the subject after initialization does not grant another admin.

To stop, press Ctrl+C in terminals 1 and 2. In terminal 3, run `docker compose stop`
to keep the containers or `docker compose down` to remove them and retain the PostgreSQL volume.

## Troubleshooting

Run diagnostic commands from the repository root.

| Symptom | Likely cause | Action |
|---|---|---|
| PostgreSQL error `28P01` | Credentials differ from those used to initialize the volume. | Check shell overrides and the backend working directory. Restore matching credentials or rotate the password without deleting the volume. |
| Health returns `503 DOWN` | PostgreSQL is unavailable. | Check `docker compose ps`, `docker compose logs postgres`, and the configured database address. |
| Session requests return `503 AUTHENTICATION_UNAVAILABLE` | Redis is unreachable or rejects authentication. | Run `docker compose exec redis redis-cli ping` and expect `PONG`. Check the backend Redis settings. |
| The backend stops and names `MCP_CREDENTIAL_ENCRYPTION_KEY` | The key is missing or is not 32 bytes in Base64. | Generate one with `openssl rand -base64 32`. If connections already exist, restore the key they were saved with. |
| Port 5173 is busy | Another process owns the Vite port. | Identify it with `lsof -iTCP:5173 -sTCP:LISTEN` and free the port before restarting Vite. |
| Vite returns 500 or 502 for API requests | The proxy cannot reach Spring Boot. | Check backend health and restart Vite with the correct `BACKEND_URL`. |
| Sign-in fails or redirects incorrectly | The issuer, client secret, or registered URLs differ from the running configuration. | Check realm discovery and the Keycloak client. Existing realms do not automatically import edits to the [realm file](../keycloak/incident-copilot-realm.json). |

## Automated tests and CI

| [CI job](../.github/workflows/ci.yml) | Environment |
|---|---|
| `backend` | JDK, Maven, and Docker. Testcontainers creates isolated services. |
| `frontend` | Node.js, npm, and Chromium. Controlled browser tests use ports 5174, 5175, and 18091. |
| `live` | Both toolchains, Chromium, and Docker Compose. Keep port 5173 free for the [isolated stack](../compose.live.yaml). |

See [Running tests](testing.md#running-tests) for commands. CI verifies changes without deploying them.

## Preparing a deployment

The repository does not define a production host or automated release process.
Check the [application settings](../backend/src/main/resources/application.yml) before release.

| Area | Deployment checks |
|---|---|
| Runtime | Leave the `local` profile disabled. Keep `SESSION_COOKIE_SECURE=true` and `HEALTH_SHOW_DETAILS=never`. |
| Data and sessions | Supply database credentials and point all backend instances at the same Redis service. Review connection pools and timeouts. |
| Identity | Set the [OIDC endpoints](specs/v1.0/002-002-configurable-oidc-provider.md), client credentials, audience, and initial admin subject. Register the public callback `/login/oauth2/code/{registrationId}` and the exact post-logout URI, which defaults to `/signed-out` on the public origin. Set `AUTH_POST_LOGOUT_REDIRECT_URI` or `AUTH_SIGN_IN_ERROR_URI` only to change these frontend pages. |
| AI chat | Verify the [configured providers](../backend/src/main/resources/models.yml) and supply any required keys through the deployment environment. To replace the [bundled investigation prompt](../backend/src/main/resources/prompts/investigation.md), set `INVESTIGATION_SYSTEM_PROMPT` to a `file:` location. The backend reads it at startup and does not start if it is missing or blank. To turn off built-in tools, list their names in `TOOLS_DISABLED`, such as `calculate,get_current_time`. An unknown name stops the backend. |
| Tool execution | Set `TOOL_EXECUTION_TIMEOUT` to a positive duration (default `5s`). Invalid values prevent startup. The default JSON result limit is 32 KiB. |
| Agent loop | Each investigation question is limited by `AGENT_LOOP_MAX_DECISION_ROUNDS` (default `10`), `AGENT_LOOP_MAX_TOOL_CALLS` (`15`), `AGENT_LOOP_MAX_CONSECUTIVE_TOOL_FAILURES` (`3`), and `AGENT_LOOP_TIMEOUT` (`120s`). All must be positive, or the backend does not start. Allow streamed responses at least this long in any proxy. |
| MCP connections | Set `MCP_CREDENTIAL_ENCRYPTION_KEY` to 32 random bytes in Base64, the same on every backend instance, and back it up. Stored credentials cannot be read with another key. Keep `MCP_ALLOW_PRIVATE_DESTINATIONS=false` so projects cannot reach internal addresses, and also restrict outbound traffic at the network. A connection test is limited by `MCP_CONNECTION_TEST_TIMEOUT` (default `10s`), `MCP_CONNECTION_TEST_CONNECT_TIMEOUT` (`3s`), `MCP_CONNECTION_TEST_MAX_RETRIES` (`2`), and `MCP_CONNECTION_TEST_INITIAL_RETRY_DELAY` (`1s`). |

- Serve the app over HTTPS on one origin. Build with `npm run build` in `frontend/` and serve `frontend/dist/`. Route [backend paths](../frontend/vite.config.ts) to Spring Boot and use `index.html` for client-side routes.
- Before switching issuers, invalidate existing sessions and plan account mapping. Matching email addresses do not transfer roles.
- Verify database backup and restore procedures. Check schema compatibility with the previous application version because an application rollback leaves database changes in place.
- After release, repeat the health, anonymous profile, and sign-in checks against the deployed URLs with an approved test identity.
