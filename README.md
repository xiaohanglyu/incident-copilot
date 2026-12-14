# incident-copilot

AI-assisted incident investigation platform. See [docs/product.md](docs/product.md) for
what it does and [docs/specs/v1.0/overview.md](docs/specs/v1.0/overview.md) for the MVP scope.

## Prerequisites

- JDK 25
- Maven 3.9 or newer
- Docker, for PostgreSQL and for the integration tests

## Run it locally

Compose runs PostgreSQL. The backend runs on your machine with Maven, so a code change
needs no image rebuild.

```bash
cp .env.example .env          # then put a real password in DB_PASSWORD
docker compose up -d          # PostgreSQL on localhost:5432

SPRING_PROFILES_ACTIVE=local mvn spring-boot:run   # reads .env on its own
```

Check that it is up:

```bash
curl -i http://localhost:8080/actuator/health
```

You should get `200` with `"status":"UP"`, and an `X-Request-ID` header. Stop PostgreSQL
(`docker compose stop postgres`) and the same call returns `503` with `"status":"DOWN"`.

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
- `SPRING_PROFILES_ACTIVE=local` — turns on debug logging and full health details.
  Keep it off anywhere that is not your machine.

Credentials never go in a committed file: they belong in the git-ignored `.env`.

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
their own PostgreSQL with Testcontainers, so they need Docker but not Compose — `mvn
verify` passes with `docker compose down`. Coverage lands in `target/site/jacoco`.

Endpoints used only to exercise validation and error handling live in the test sources
(`TestSupportController`) and are never packaged.

## License

[Apache License 2.0](LICENSE)
