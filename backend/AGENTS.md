# Backend Guidelines

## Architecture

### Package Structure

- Group code by business domain first, then by responsibility.
- Create subpackages only as needed.
- Group reusable code by responsibility under `common`, such as
  `common.pagination`, `common.exception`, and `common.filter`.
- Keep `common` independent of business domains.

### Layer Responsibilities

- `controller`: Map HTTP requests to service calls and return responses.
- `service`: Coordinate business operations and define transaction boundaries.
- `repository`: Handle data access.
- `domain`: Encapsulate business types, rules, and invariants.
- `dto`: Define request and response structures.
- Do not access repositories directly from controllers.
- Keep HTTP concerns out of services, repositories, and domain classes.

## Java Conventions

### Comments

- Prefer clear names over comments. Do not add comments that restate method names, parameters, or return types.
- Use comments to explain non-obvious business rules, constraints, or design decisions.
- Use `//` for implementation comments.
- Use Javadoc only for contracts the signature cannot express, such as null semantics, exceptions, side effects, or thread safety.
- Always use multiline Javadoc, even for a single sentence.

### Naming

- Use descriptive names that express intent.
- Do not use unnecessary abbreviations or generic names such as
  `data`, `info`, `obj`, `tmp`, and `result`.

### Classes

- Use PascalCase for classes, interfaces, and records.
- Use nouns or noun phrases for class names.
- Give each class a clear responsibility.
- Before creating a class, check whether an existing class already
  owns that responsibility. Do not duplicate it across domains.
- Do not group unrelated methods in a utility class.
- Do not introduce interfaces without a concrete need.
- Use composition instead of inheritance for code reuse.

### Methods

- Use camelCase for method names.
- Use a verb followed by its object. Do not include the object when
  it is obvious from the enclosing class.
- Start boolean method names with `is`, `has`, `can`, or `should`.
- Do not use vague verbs such as `handle`, `process`, or `do` unless
  their meaning is clear from the domain.
- Factory, conversion, and accessor methods may use noun phrases, such as `incidentNotFound` and `summaryOf`.
- Use consistent verbs for similar operations across the codebase.

### Variables

- Use camelCase for parameters and non-constant variables.
- Use UPPER_SNAKE_CASE for constants.
- Use plural nouns for collections.
- Use short names only when their meaning is clear from context.
- Keep variables within the smallest practical scope.
- Do not reuse a variable for different purposes.

### Control Flow

- Use guard clauses and early returns to reduce nesting.
- Do not use `else` when the preceding branch always returns or throws.

## Spring Conventions

### Controllers

- Group endpoints by resource.
- Define the shared resource path with class-level `@RequestMapping`.
- Use relative paths in method-level mappings.
- Use class-level `@PreAuthorize` when all endpoints share the same
  authorization rule. Otherwise, use method-level `@PreAuthorize`.

### Exception Handling

- Centralize HTTP exception handling in `common.exception.ApiErrorHandler`.
- Do not create domain-specific handlers for shared request parsing
  or type conversion errors.

## Logging

- Do not change an existing method's structure or control flow solely to add logging.
- Log the start and completion of key service operations at DEBUG level.
- Log important business decisions and state transitions.
- Log external service calls, outcomes, and durations.
- Include relevant identifiers for troubleshooting.
- Avoid duplicate exception logging.
- Never log credentials, tokens, or sensitive data.
