# 001 - Backend Foundation

## Goal

Establish a runnable, testable, and maintainable backend foundation for Incident Copilot.

## Requirements

### Project Setup

- Initialize a Spring Boot application with Java 25.
- Use Maven for builds and dependency management.
- Organize source code by feature.

### Configuration

- Support separate local and test configurations.
- Allow environment variables to override configuration defaults.
- Provide a local configuration example with placeholders for credentials.

### Database

- Configure PostgreSQL connectivity and connection pooling.
- Manage database schema changes through Flyway.
- At startup, validate the Flyway migration history and apply pending migrations.
- Fail startup if validation or migration fails.

### API Foundation

- Provide centralized exception handling.
- Return JSON errors with `code`, `message`, and `requestId`.
- Return HTTP 400 for invalid input. For field validation failures, include
  a `fieldErrors` array with a `field` and a `message` for each violation.
- Return HTTP 500 with a generic message for unexpected exceptions.
- Generate a unique ID for each HTTP request and return it in the
  `X-Request-ID` header on both successful and error responses.

### Observability

- Configure application logging.
- Include the request ID in all log entries associated with that request.
- Expose a health endpoint that returns HTTP 200 when healthy and HTTP 503
  when PostgreSQL is unreachable.

### Testing

- Run unit and integration tests with `mvn verify`.
- Use Testcontainers for isolated PostgreSQL integration tests that run
  independently of Docker Compose.
- Use test-only endpoints to exercise request validation and unexpected exceptions.

### Local Development

- For this feature, Docker Compose starts only PostgreSQL.
- Run the backend on the developer's machine using Maven.
- Document prerequisites, environment variables, and commands to start
  PostgreSQL, build and run the backend, check its health, and run tests.

## Constraints

- Do not hardcode credentials or secrets.
- Do not expose internal exception details to API clients.
- Do not log sensitive information.
- The backend must build, run, and pass tests without frontend assets, AI
  models, API keys, or external application services other than PostgreSQL.
- Avoid introducing unnecessary abstractions or dependencies.

## Out of Scope

- Authentication and authorization.
- Business domain entities.
- AI and LLM integration.
- External service integrations.
- Frontend implementation.
- Distributed tracing.
- Production deployment.

## Acceptance Criteria

- [ ] Following the local setup instructions starts only PostgreSQL in Compose and the backend on the host.
- [ ] The backend connects using database settings supplied through environment variables.
- [ ] Startup applies pending migrations to an empty database. Restarting skips previously applied migrations.
- [ ] A migration failure or a checksum mismatch in an applied migration prevents startup.
- [ ] The health endpoint returns HTTP 200 when healthy and HTTP 503 if PostgreSQL becomes unreachable after startup.
- [ ] Field validation failures return HTTP 400 with `code`, `message`, `requestId`, and `fieldErrors`.
- [ ] Unexpected exceptions return HTTP 500 with `code`, a generic `message`, and `requestId`.
- [ ] Error responses omit stack traces, exception class names, and internal exception messages.
- [ ] Each request receives a distinct `X-Request-ID` on success and failure. It matches the request logs and any error body's `requestId`.
- [ ] With Compose stopped, `mvn verify` passes all unit and integration tests using an isolated Testcontainers PostgreSQL instance for database tests.
- [ ] The documented build, startup, health check, and test commands work without frontend assets, AI models, or API keys.
