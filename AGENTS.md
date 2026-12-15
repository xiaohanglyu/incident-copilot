# AGENTS.md

## Coding Conventions

### Java Package Structure

- Group code by business domain first, then by responsibility. Create
  subpackages such as `controller`, `service`, and `repository` only as needed.
- Use `domain` for business types and rules (e.g. `access.domain.Role`)
  and `dto` for request and response types.
- Group reusable code by responsibility under `common`, such as
  `common.pagination`, `common.exception`, and `common.filter`.
  Keep `common` independent of business domains.

### Naming

- Use PascalCase for classes, interfaces, and records.
- Use camelCase for methods, parameters, and local variables.
- Use UPPER_SNAKE_CASE for constants.
- Use nouns for classes and verb phrases for methods.
- Use descriptive names that express intent.
- Prefer domain terminology defined in docs/glossary.md.
- Avoid unnecessary abbreviations and generic names such as
  data, info, obj, tmp, and result.
- Use is, has, can, or should for boolean methods where appropriate.
- Use consistent terminology across layers.

### Classes

- Give each class a clear responsibility.
- Avoid generic utility classes without a cohesive purpose.
- Do not introduce interfaces without a concrete need.
- Prefer composition to inheritance.

### Method Naming

- Use camelCase for method names.
- Start method names with a verb.
- Prefer the verb-object pattern when applicable.
- Omit the object when it is obvious from the enclosing class.
- Use is, has, can, or should for boolean methods.
- Avoid vague verbs such as handle, process, and do
  unless their meaning is clear from the domain.
- Use consistent verbs for similar operations across the codebase.

### Variables

- Use names that describe meaning and purpose.
- Keep variables within the smallest practical scope.
- Use plural nouns for collections.
- Avoid reusing variables for different purposes.
- Use short names only when their meaning is obvious
  from the surrounding context.

### Control Flow

- Prefer guard clauses and early returns to deeply nested conditionals.
- Keep the main execution path easy to follow.
- Avoid unnecessary else blocks after return or throw statements.

## API Conventions

- Prefix application API paths with `/api/v1`. Keep framework-managed
  endpoints on their standard paths.
- Use lowercase kebab-case for path segments and plural nouns for collections.
- Use camelCase for path parameters, query parameters, and JSON fields.
- Use JSON for application API request and response bodies.
- Return successful payloads directly and use `ApiError` for errors.
- Paginate all list endpoints with a default page size of 10 and a maximum of 100.
  Use offset pagination unless cursor pagination is explicitly specified in the feature spec.

## Testing

- Cover all business logic branches with unit tests.
- Cover happy paths, edge cases, and failure scenarios.
- Include boundary value tests where applicable.
- For bug fixes, add or update regression tests to reproduce the bug and verify the fix.
- Use integration tests for database interactions and external integrations.
- Update the shared Postman collection when adding or changing API endpoints.
- Cover the main success and failure cases locally, with Postman assertions for the status code and relevant response headers or body.
- Test observable behavior rather than implementation details.
- Do not test private methods directly.
- Follow the Arrange-Act-Assert pattern.
- Use descriptive test names that express the expected behavior.
- Do not modify existing tests solely to make them pass.
- Run relevant tests after making changes.

## Safety and Permissions

- Never commit credentials, secrets, or sensitive data.
- Never discard or overwrite unrelated local changes.
- Do not weaken authentication or authorization checks.
- Do not modify requirements or acceptance criteria without approval.
- Ask before introducing new external dependencies.
- Ask before making breaking API or database schema changes.
- Ask before executing destructive commands.
- Do not commit or push changes unless explicitly requested.
