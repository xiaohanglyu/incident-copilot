# 009 - Test Maintainability

## Goal

Reduce repeated integration setup and make business decisions testable in isolation.

## Problems

- Investigation suites repeat incident reporting, session paths, and test user setup.
- Several permission and lifecycle decisions are exercised mainly through full HTTP workflows.

## Requirements

- Reuse existing test helpers for authentication, project membership, and incident setup where they fit.
- Share repeated investigation setup and request path construction across chat, session, and streaming suites.
- Keep the action and scenario-specific assertions visible in each test.
- Cover business decisions through public interfaces with isolated unit tests.
- Retain integration coverage for real grants, database constraints, transactions, and provider interactions.

## Constraints

- Keep test data and fake provider state isolated between scenarios.
- Preserve existing assertions and failure coverage.
- Use the shared PostgreSQL image selection for integration tests.
- Do not change production behavior or add test-only production endpoints.

## Acceptance Criteria

- [ ] Chat, session, and streaming tests use shared helpers for common incident setup and session paths.
- [ ] Each affected suite runs independently and as part of backend verification.
- [ ] Unit tests cover preserving the last active admin and the last active project owner.
- [ ] Unit tests distinguish project-wide, shared-only, and denied incident reads.
- [ ] Unit tests cover accepted and rejected session model changes with pending and completed replies.
- [ ] Integration tests still exercise concurrent first sends and persisted partial replies.
- [ ] The full backend verification suite passes without newly skipped tests.
