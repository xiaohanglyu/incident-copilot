# incident-copilot

AI-assisted incident investigation platform. See [docs/product.md](docs/product.md) for
what it does and [docs/specs/v1.0/overview.md](docs/specs/v1.0/overview.md) for the MVP scope.

## Prerequisites

- JDK 25
- Maven 3.9 or newer
- Docker, for PostgreSQL, Redis, Keycloak, and the integration tests
- Node.js 22.22 or newer, with npm, for the frontend

## Run it locally

Run Compose from the repository root. It starts PostgreSQL, Redis (login sessions),
and Keycloak (sign-in). Run the Spring Boot application from [backend/](backend/)
with Maven. The local profile shares the root `.env` with Compose.

```bash
cp -n .env.example .env       # preserve an existing .env
# Fill in the secrets in .env, including REDIS_PASSWORD, before starting Compose.
docker compose up -d          # PostgreSQL :5432, Redis :6379, Keycloak :8180

cd backend
SPRING_PROFILES_ACTIVE=local mvn spring-boot:run
```

PostgreSQL is 18.7. If you ran this project on 17.2 before, your data is in the old
volume `incident-copilot_postgres-data`: follow the
[upgrade](docs/database.md#upgrade-from-postgresql-172) before you start the backend,
or it creates an empty database.

For IntelliJ IDEA, load `backend/pom.xml` as a Maven project, set the run
configuration's working directory to `backend/`, and activate the `local` profile.

Start the frontend in another terminal. It runs on its own, but it forwards `/api`
and the sign-in paths to the backend on port 8080:

```bash
cd frontend
npm ci                        # first time, and after package-lock.json changes
npm run dev                   # http://localhost:5173
```

See the [frontend README](frontend/README.md) for tests and builds.

In a second terminal at the repository root, check that the backend is up:

```bash
curl -i http://localhost:8080/actuator/health
```

You should get `200` with `"status":"UP"`, and an `X-Request-ID` header. Stop PostgreSQL
(`docker compose stop postgres`) and the same call returns `503` with `"status":"DOWN"`.

### Sign in

Keycloak imports the `incident-copilot` realm from `keycloak/incident-copilot-realm.json`
on first start. It holds a confidential client `incident-copilot` and four test users:
`alice` (the first admin), `bob`, `carol`, who has no roles, and `dave`. Their password is
`KEYCLOAK_TEST_USER_PASSWORD` from `.env`. The realm file has placeholders only; Compose
fills them in from `.env`.

Keycloak reads the realm file only when it creates the realm. If your Keycloak container
is older than `dave`, recreate it once:

```bash
docker compose rm -sf keycloak && docker compose up -d keycloak
```

1. Start the backend and the frontend (`npm run dev` in `frontend/`).
2. Open http://localhost:5173, choose **Sign in** and sign in as `alice`.
3. Keycloak sends you back to the app, which shows `Welcome, Alice Chen`.

Working on the backend alone? Set `AUTH_POST_LOGIN_URI=/api/v1/me`, then open
http://localhost:8080/oauth2/authorization/keycloak. After sign-in you land on your
profile as JSON instead of the app.

The client registers these URIs with Keycloak. Change them in Compose if you change
`SERVER_PORT` or the frontend port:

- redirect URIs: `http://localhost:8080/login/oauth2/code/keycloak` and
  `http://localhost:5173/login/oauth2/code/keycloak`
- post-logout redirect URIs: `http://localhost:8080/signed-out.html` and
  `http://localhost:5173/signed-out.html`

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
2. In Postman, open **Vault** and add a secret named `keycloakTestUserPassword` with the
   `KEYCLOAK_TEST_USER_PASSWORD` value from `.env`. The vault stays on your machine; never
   paste the value into a request, the environment, or any file in the repository.
3. Start the stack and the backend as above.
4. Run a folder with the Collection Runner, in order:
   - `002 Authentication`: 15 cases. Cases 05-08 sign Alice in, case 14 signs her out.
   - `003 Access Management`: 33 cases. Cases 02-09 sign in Alice and Bob. Alice must
     be the admin (see [Access management](#access-management)). Each run creates a
     project named `Postman <timestamp>` owned by Bob, in which Bob adds Alice by
     email (cases 23-28), and disables it at the end.
   - `006 Model Registry`: 23 cases. Cases 02-09 sign in Alice and Bob. Bob is refused,
     Alice reads providers and models, and case 23 tests the first provider's connection.
     The checks pass for any `models.yml`, even an empty one, and whether or not the
     model server is running.
   - `007 Project Chat`: 20 cases. Cases 02-09 sign in Alice and Bob. Alice creates a
     project owned by Bob, Bob lists its models and chats, and Alice disables it at the
     end. Cases 16 and 17 send a real prompt to the first model listed, so start that
     model first (for `local-llama`, the `llama-server`). With no model available they
     are skipped.
   - `008 Incident Management`: 32 cases. Cases 02-09 sign in Alice and Bob. Alice
     creates a project owned by Bob. Bob reports an incident, finds it by its number,
     takes it through investigation, resolution and a reopen, and cancels it as a
     duplicate, with the refused changes in between. Alice disables the project at the
     end. No model is needed.

The folders sign in on their own, the way a browser does: they start sign-in at the
backend, read Keycloak's login form, post the user name and password, and follow the
callback back to the backend. The new `SESSION` lives in a run variable only, never in a
file. If the password is wrong, the "signs in at Keycloak" case fails with `200`. The
password goes into the form as is, so it must not contain `&`, `+`, `%`, or spaces.

The requests turn off Postman's cookie jar and redirects, so the scripts decide which
cookie each request sends, and the logout case sees the `303` itself instead of
following it to Keycloak.

### Stop

Shut everything down with `docker compose down`. The database volume survives, so the
migration history is still there next time.

## Configuration

Shared settings live in `backend/src/main/resources/application.yml`. The `local`
profile adds `application-local.yml` and reads `../.env` from the backend working
directory. Keep a single `.env` at the repository root. Environment variables
take precedence.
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
- `OIDC_REGISTRATION_ID`, `OIDC_ISSUER_URI`, `OIDC_AUTHORIZATION_URI`, `OIDC_TOKEN_URI`,
  `OIDC_JWK_SET_URI`, `OIDC_USER_INFO_URI`, `OIDC_END_SESSION_URI` — the identity
  provider. The `local` profile points them at the Keycloak in Compose; anywhere else
  they must all be set. See [Use another OIDC provider](#use-another-oidc-provider).
- `OIDC_CLIENT_ID`, `OIDC_CLIENT_SECRET` — the confidential client. The secret is
  required. Compose gives Keycloak the same secret.
- `OIDC_ACCESS_TOKEN_AUDIENCE` — the `aud` the access token must carry,
  `incident-copilot` by default.
- `AUTH_POST_LOGIN_URI`, `AUTH_SIGN_IN_ERROR_URI`, `AUTH_POST_LOGOUT_REDIRECT_URI` —
  where the browser goes after sign-in, a failed sign-in, and logout.
- `BOOTSTRAP_ADMIN_SUBJECT` — the OIDC `sub` of the first admin. Empty by default in
  every profile, so nobody becomes admin until it is set. `.env.example` sets it to the
  test user `alice`. See [Access management](#access-management).
- `KEYCLOAK_ADMIN_PASSWORD`, `KEYCLOAK_TEST_USER_PASSWORD` — used by Compose only.
- `MODEL_API_KEY_<NAME>` — model provider keys, one per provider that needs one. See
  [Model registry](#model-registry).
- `MODEL_INVOCATION_TIMEOUT` — the longest a whole model call may take, streamed or
  not, `120s` by default. See [Project Chat](#project-chat).
- `SPRING_PROFILES_ACTIVE=local` — turns on debug logging and full health details and
  allows the session cookie over plain HTTP.
  Keep it off anywhere that is not your machine.

Credentials never go in a committed file: they belong in the git-ignored `.env`.

## Authentication

Users sign in through an OIDC provider, Keycloak by default, with the authorization
code flow and PKCE. The backend keeps the tokens; the browser only gets an opaque
`SESSION` cookie, stored in Redis, so a session works on every instance and survives a
restart.

- Every endpoint needs a session except `GET /actuator/health` and the sign-in flow.
  Without one you get `401` with `"code": "UNAUTHENTICATED"`, never a redirect.
- Writes, logout included, need the CSRF token from `GET /api/v1/csrf`. Without it you
  get `403` with `"code": "FORBIDDEN"`.
- If Redis is down, requests that need a session get `503` with
  `"code": "AUTHENTICATION_UNAVAILABLE"`. Health still reports PostgreSQL only.
- The first sign-in creates a local user in `app_user`, keyed by the token's issuer and
  subject, never by email. Later sign-ins refresh the name and email.

### Use another OIDC provider

Locally and in tests the provider is Keycloak. A deployment can use another provider
by changing settings only, as long as the provider supports all of this:

- Authorization code flow with PKCE (`S256`).
- A confidential client that authenticates with `client_secret_basic`.
- ID tokens and JWT access tokens signed with RS256, with keys published at the JWK set
  URL. The access token's `aud` must contain `OIDC_ACCESS_TOKEN_AUDIENCE`, and its `sub`
  must match the ID token's.
- A user info endpoint that returns `sub`, `name`, and `email`.
- OIDC RP-initiated logout through an end-session endpoint.

Every token, session, and CSRF check above stays the same.

Set the `OIDC_*` endpoints from the provider's discovery document
(`<issuer>/.well-known/openid-configuration`). Read it once, at deploy time, from a source
you trust. The backend never fetches it: it starts, and existing sessions keep working,
while the provider is down.

The backend refuses to start if any value is missing, a URL is malformed, or an endpoint
is not `https`. Plain `http` is allowed only for `localhost`, `127.0.0.1`, and `[::1]`.

`OIDC_REGISTRATION_ID` is only part of the URLs, for example `enterprise`:

- sign-in starts at `/oauth2/authorization/enterprise`;
- register the callback `https://<backend>/login/oauth2/code/enterprise` with the
  provider, exactly;
- register `AUTH_POST_LOGOUT_REDIRECT_URI` (by default `https://<backend>/signed-out.html`)
  as a post-logout redirect URI.

The sign-in error and signed-out pages link to the configured sign-in on their own.

A user is identified by the token's issuer and subject together, so a different issuer
means different users:

- When you switch a running deployment to a new issuer, end all sessions first.
  Stop the backend, delete the `spring:session:*` keys in Redis, then start it with the
  new settings. Otherwise an old session keeps working under the old identity.
- After the switch, each person gets a new local user with no roles, even with the same
  email or subject. Accounts are never linked by email or subject alone. Moving an old
  user to the new identity is a manual, verified change to `app_user`.

## Access management

Roles live in the database and are checked on every request, so a change applies on the
next request on every instance, without signing in again.

- `ADMIN` is global: it manages users, roles, and projects.
- `PROJECT_OWNER`, `ON_CALL_ENGINEER`, and `STAKEHOLDER` hold only in one project. An
  owner manages the members of their own project.
- A user with no role can sign in and read their own profile, and nothing else.

**The first admin.** Set `BOOTSTRAP_ADMIN_SUBJECT` to the `sub` of a user at the
configured issuer. The first time that user signs in, they become `ADMIN`. This happens
once per database: if an active admin already exists, or after it has happened, the
setting does nothing. Email never counts, and neither does who signs in first. Locally,
`alice` has a fixed `sub` in the realm file and `.env.example` names it, so she is the
admin after her first sign-in. An older `.env` needs that line added.

**Rules.** Nobody can change their own roles or status. The last active admin cannot
lose `ADMIN` or be disabled, and an active project always keeps an active owner. These
return `409` with `SELF_MODIFICATION_NOT_ALLOWED`, `LAST_ACTIVE_ADMIN`, or
`LAST_ACTIVE_PROJECT_OWNER`.

**Adding members.** An admin or owner adds an existing user with
`POST /projects/{projectId}/members` and either `email` or `userId`, plus `roles`:

```json
{ "email": "alex@example.com", "roles": ["ON_CALL_ENGINEER"] }
```

The email must match a whole address, ignoring case and surrounding spaces. Emails can
repeat across accounts, disabled ones included: when more than one matches, the request
fails with `409 AMBIGUOUS_EMAIL` and must be sent again with `userId`. A missing account
is `404 USER_NOT_FOUND`, and an existing member is `409 ALREADY_PROJECT_MEMBER`; change
their roles with `PUT` instead. Owners cannot search the user directory, and a project
they do not manage answers `403` without looking anyone up.

**Disabled users.** Disabling a user ends all their sessions: their next request gets
`403 USER_DISABLED`, and later ones `401`. They cannot sign in until an admin enables
them again, and then they must sign in again.

Endpoints, all under `/api/v1`:

| Who | Endpoints |
| --- | --- |
| Anyone signed in | `GET /me/roles`, `GET /me/permissions`, `GET /projects` (their own) |
| Admin | `GET /roles`, `GET /users`, `GET /users/{userId}`, `PUT /users/{userId}/roles`, `PATCH /users/{userId}/status`, `POST /projects`, `PATCH /projects/{projectId}/status` |
| Admin or the project's owner | `GET /projects/{projectId}/members`, `POST /projects/{projectId}/members`, `PUT /projects/{projectId}/members/{userId}/roles`, `DELETE /projects/{projectId}/members/{userId}`, `PATCH /projects/{projectId}` |
| Admin or any project member | `GET /projects/{projectId}` |

Lists take `page` (from 0) and `size` (10 by default, at most 100). `GET /users` also
takes `id`, `displayName`, `email`, `role`, `status`, and
`sort=createdAt|displayName|lastLoginAt[,asc|desc]`. Writes need the CSRF token.

## Model registry

Model providers and their models are defined in `backend/src/main/resources/models.yml`.
Admins see them under **Model Registry**, or through `GET /api/v1/model-providers`,
`/api/v1/model-providers/{providerId}`, `/api/v1/models` (optionally `?providerId=`) and
`/api/v1/models/{modelId}`. Reading the registry never contacts a provider, so
**Available** only means the configuration is complete.

To check that the backend can actually reach a provider, open the provider or one of its
models and choose **Test connection**, or send
`POST /api/v1/model-providers/{providerId}/connection-tests` with the CSRF token. The
backend asks the provider for its model list (`GET {base-url}/models`), sends no prompt,
and answers `200` with one outcome: `CONNECTED`, `TIMEOUT`, `UNREACHABLE`,
`AUTHENTICATION_FAILED` or `PROVIDER_ERROR`. It also says which configured models the
provider lists. The result is not saved. A disabled provider or one missing its key is
refused with `409` before any request. The test gives up after
`MODEL_CONNECTION_TEST_TIMEOUT` (10 seconds by default).

The packaged file has one provider, `local-llama`: a llama.cpp `llama-server` serving
Gemma 4 26B on a machine in your network. Put its address in `.env`, so no network
address is committed:

```bash
MODEL_BASE_URL_LOCAL_LLAMA=http://<machine-ip>:8080/v1
```

Without it the backend uses a `localhost` placeholder; the registry still lists the
model, since it never contacts the provider. To add a provider or model, edit
`models.yml` (the file shows an example) and restart the backend. A change to the file
needs a rebuild, because it is packaged in the jar.

- Keys never go in `models.yml`. Write `api-key: ${MODEL_API_KEY_PRIMARY:}`, list the
  name in `.env.example`, and put the value in `.env` or the deployment's environment.
- Leave `api-key` out for an endpoint that needs no key. Such an endpoint may use
  `http`; an endpoint with a key must use `https`.
- A declared key that ends up empty makes the provider and its models unavailable. The
  backend still starts.
- IDs must be unique and stay the same across deployments. Never reuse a retired ID.
- Invalid entries stop the backend at startup with the setting and the reason, for
  example `incident-copilot.ai.providers[0].models[0].max-output-tokens: must not exceed
  context-window`. The message never shows the value.

## Project Chat

Any member of an active project, and any admin, can open **Project Chat** in that
project, pick a model, and send one prompt. The reply comes back whole, or word by word
when "Show the reply as it is written" is on. **Stop** ends it. The model sees only that
one prompt: no project data, no incidents, no earlier messages. Nothing is saved, and
leaving the page clears it.

The API:

- `GET /api/v1/projects/{projectId}/models` lists the models you can use now, as `id`
  and `displayName`.
- `POST /api/v1/projects/{projectId}/chat/messages` with `{"modelId": "...", "prompt":
  "..."}`. With `Accept: application/json` (the default) it returns `{"text": "..."}`.
  With `Accept: text/event-stream` it sends `delta` events with `{"text": "..."}`, then
  one `done` event, or an `error` event in the usual error shape.

For example, with the session and CSRF token from [Log out](#log-out):

```bash
curl -N http://localhost:8080/api/v1/projects/<project-id>/chat/messages \
  -H 'Cookie: SESSION=<session>' -H 'X-CSRF-TOKEN: <token>' \
  -H 'Content-Type: application/json' -H 'Accept: text/event-stream' \
  -d '{"modelId":"local-gemma-4-26b","prompt":"Say hello"}'
```

Each call is one request to the provider: no retries and no fallback to another model.
`MODEL_INVOCATION_TIMEOUT` covers the whole call. Errors:

- `404 MODEL_NOT_FOUND`: no such model.
- `409 MODEL_UNAVAILABLE`: the model or its provider is turned off or has no key.
- `502 MODEL_PROVIDER_ERROR`: the provider failed or sent something unreadable.
- `504 MODEL_TIMEOUT`: the call ran past the timeout.

Once a stream has started, a failure arrives as an `error` event instead, and the text
so far stays on screen marked "Incomplete". When the browser stops or leaves, the
backend hangs up on the provider.

Logs record the model, provider, project, user, outcome and duration of each call, never
the prompt, the reply, a key, or the provider's error text. To keep it that way, Spring
AI's own logging is off, and the backend refuses to start when `OPENAI_LOG` is set,
because that variable makes the OpenAI client print every request and response.

## Database migrations

Migrations are SQL files in `backend/src/main/resources/db/migration`, named `V<n>__<name>.sql`.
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

From the repository root, run `mvn -f backend/pom.xml verify`. Alternatively,
run Maven inside the backend module:

```bash
cd backend
mvn verify
```

Unit tests (`*Test`) and integration tests (`*IT`) both run. The integration tests start
their own PostgreSQL, Redis, and Keycloak with Testcontainers, so they need Docker but
not Compose — `mvn verify` passes with `docker compose down`. The sign-in tests use the
same realm file as Compose. `ConfigurableOidcProviderIT` signs in through a small fake
provider instead (`FakeOidcProvider`), with other endpoint paths and the registration ID
`enterprise`, to show a provider change needs settings only. Coverage lands in
`backend/target/site/jacoco`.

Endpoints used only to exercise validation and error handling live in the test sources
(`TestSupportController`) and are never packaged.

## License

[Apache License 2.0](LICENSE)
