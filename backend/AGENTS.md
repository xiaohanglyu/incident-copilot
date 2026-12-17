# Backend Guidelines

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
- Do not include the object in the method name when it is obvious from the enclosing class.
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

## Logging

- Log the start and completion of key service operations at DEBUG level.
- Log important business decisions and state transitions.
- Log external service calls, outcomes, and durations.
- Include relevant identifiers for troubleshooting.
- Avoid duplicate exception logging.
- Never log credentials, tokens, or sensitive data.
