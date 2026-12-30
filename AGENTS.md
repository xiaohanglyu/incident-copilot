# Agents Guidelines

## Task-Specific Reading

- Read `backend/AGENTS.md` before modifying backend code.
- Read `frontend/AGENTS.md` before modifying frontend code.
- Read `docs/AGENTS.md` before editing documentation and check for required documentation updates before completing implementation tasks.
- Read `docs/architecture.md` before changing service boundaries.
- Read `docs/database.md` before changing table schemas.
- Read `docs/deployment.md` when preparing a deployment.
- Read `docs/specs/spec.md` before writing specs.
- If a guide is missing, flag it and check relevant specs, migrations, or deployment config.

## Coding Conventions

- Use blank lines to separate logical steps within methods and functions. Keep closely related statements together.
- Always insert a blank line before an `if` statement, even when it checks a value assigned on the previous line. This rule does not apply to `else if` or the first statement in a block.
- Use consistent domain terminology across frontend and backend.
- Prefer the terms defined in [the glossary](docs/glossary.md).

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
- Add or update tests for behavior changes.
- Add regression tests for bug fixes.
- Run relevant tests after changes.
- Never modify tests solely to make them pass.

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
