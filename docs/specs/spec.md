# Writing Specs

## Templates

- [Version overview](templates/overview.md) for release planning.
- [Simple feature](templates/simple.md) by default.
- [Complex feature](templates/complex.md) only when interacting rules or failure recovery need a separate design section.
- [Refactoring](templates/refactoring.md) for changes to internal structure that preserve observable behavior.

Follow the template exactly. Remove placeholder comments and use "None" for empty sections.

## Writing Rules

- Use short, direct sentences and one rule per bullet.
- Use consistent terminology from the [glossary](../glossary.md).
- Use tables for permissions, state transitions, and API contracts.
- Use Mermaid diagrams in Proposed Design to clarify complex workflows,
  component interactions, state transitions, and entity relationships.
- Do not use diagrams to repeat information already clear from tables.
- Keep the goal to one sentence.
- Keep each spec self-contained and focused on its scope.
- Keep each acceptance criterion independently verifiable.
- Ask the user for approval before editing a completed spec, including editorial changes.
- In feature specs, state exclusions directly. Do not cite later feature or sub-spec IDs.
- Keep release sequencing in the version overview.
- Do not repeat rules.
- Do not add unnecessary cross-references.