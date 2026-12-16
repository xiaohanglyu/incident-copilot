# AGENTS.md

## Task-Specific Reading

- Read `docs/architecture.md` before changing service boundaries.
- Read `docs/database.md` before changing table schemas.
- Read `docs/deployment.md` when preparing a deployment.
- Read `docs/specs/spec.md` before writing specs.
- If a guide is missing, flag it and check relevant specs, migrations, or deployment config.

## Coding Conventions

- Use blank lines to separate logical steps within methods. Keep closely related statements together.

### Backend

#### Package Structure

- Organize by business domain, then by responsibility. Create subpackages
  like `controller`, `service`, and `repository` only as needed.
- Use `domain` for business types and rules, and `dto` for requests and responses.
- Group reusable code by responsibility under `common`.
  Keep it independent of business domains.

#### Naming

- Use PascalCase for types, camelCase for methods and variables,
  and UPPER_SNAKE_CASE for constants.
- Use descriptive, consistent terminology across layers. Prefer `docs/glossary.md`.
- Use nouns for classes and plural nouns for collections.
- Avoid unnecessary abbreviations, generic names, and vague verbs.
- Prefer consistent verb-object method names. Omit obvious objects.
- Prefix boolean methods with `is`, `has`, `can`, or `should`.

#### Code Design

- Give each class a single responsibility. Avoid generic utility classes.
- Introduce interfaces only when needed. Prefer composition over inheritance.
- Minimize variable scope and avoid reusing variables for different purposes.
- Prefer guard clauses and early returns. Avoid deep nesting and
  unnecessary `else` blocks after `return` or `throw`.

#### Logging

- Log the start and completion of key service operations at DEBUG level.
- Log important business decisions and state transitions.
- Log external service calls, outcomes, and durations.
- Include relevant identifiers for troubleshooting.
- Avoid duplicate exception logging.
- Never log credentials, tokens, or sensitive data.

### Frontend

- Organize by feature. Keep shared components feature-independent.
- Use kebab-case for filenames and PascalCase for React components.
- Use strict TypeScript and avoid `any`.
- Use TanStack Query for server state and the shared API client for requests.
- Support mobile and desktop layouts.

#### Logging

- Log key user actions and API request lifecycles at DEBUG level.
- Log important state transitions and unexpected errors.
- Include request IDs when available.
- Avoid logging component renders and frequent UI events.
- Never log credentials, tokens, or sensitive data.

## API Conventions

- Prefix application endpoints with `/api/v1`. Preserve framework-managed paths.
- Use lowercase kebab-case for paths and plural nouns for collections.
- Use camelCase for path parameters, query parameters, and JSON fields.
- Use JSON for request and response bodies.
- Return successful payloads directly and `ApiError` for errors.
- Paginate all list endpoints (default 10, max 100). 
- Use offset pagination unless the feature spec requires cursor pagination.

## Testing

- Read and follow the [testing guide](docs/testing.md) before changing behavior or tests.
- Add or update tests for behavior changes, including regression tests for bug fixes.
- Run relevant tests after changes. Never modify tests solely to make them pass.

## Safety and Permissions

- Never commit credentials, secrets, or sensitive data.
- Never discard or overwrite unrelated local changes.
- Never weaken authentication or authorization.
- Ask before:
  - Changing requirements or acceptance criteria.
  - Adding external dependencies.
  - Making breaking API or database schema changes.
  - Running destructive commands.
- Only commit or push when explicitly requested.
