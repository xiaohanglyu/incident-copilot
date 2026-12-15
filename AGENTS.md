# AGENTS.md

## Task-Specific Reading

- Read `docs/architecture.md` before changing service boundaries.
- Read `docs/database.md` before changing table schemas.
- Read `docs/deployment.md` when preparing a deployment.
- If a guide is missing, flag it and check relevant specs, migrations, or deployment config.

## Coding Conventions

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
- Avoid unnecessary abbreviations, generic names, and vague verbs.
- Use nouns for classes and plural nouns for collections.
- Prefer consistent verb-object method names. Omit obvious objects.
- Prefix boolean methods with `is`, `has`, `can`, or `should`.

#### Code Design

- Give each class a single responsibility. Avoid generic utility classes.
- Introduce interfaces only when needed. Prefer composition over inheritance.
- Minimize variable scope and avoid reusing variables for different purposes.
- Prefer guard clauses and early returns. Avoid deep nesting and
  unnecessary `else` blocks after `return` or `throw`.

### Frontend

- Organize by feature. Keep shared components feature-independent.
- Use kebab-case for filenames and PascalCase for React components.
- Use strict TypeScript and avoid `any`.
- Use TanStack Query for server state and the shared API client for requests.
- Support mobile and desktop layouts.

## API Conventions

- Prefix application endpoints with `/api/v1`. Preserve framework-managed paths.
- Use lowercase kebab-case for paths and plural nouns for collections.
- Use camelCase for path parameters, query parameters, and JSON fields.
- Use JSON for request and response bodies.
- Return successful payloads directly and `ApiError` for errors.
- Paginate all list endpoints (default 10, max 100). 
- Use offset pagination unless the feature spec requires cursor pagination.

## Testing

- Unit test all business logic branches, including success, failure,
  edge cases, and boundary values.
- Add or update regression tests for bug fixes.
- Test observable behavior using Arrange-Act-Assert and descriptive
  test names. Do not test private methods directly.
- Run relevant tests after changes. Never modify tests solely to make them pass.

### Backend

- Use integration tests for database and external interactions.
- For API changes, update the shared Postman collection with main
  success and failure cases. Assert status codes and relevant headers or body.

### Frontend

- Use Vitest for unit and component tests.
- Use Playwright for end-to-end tests.
- Cover user interactions, loading, empty, success, and error states.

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
