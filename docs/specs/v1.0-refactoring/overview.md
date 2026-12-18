# Refactoring v1.0 - Backend

## Goal

Bring the backend into line with current conventions while preserving existing application behavior.

## Features

Work through the phases in order. Keep each change small enough to review with its tests in one pull request.
Link each spec when drafted. Mark an item Done after verifying its acceptance criteria.

**Phase 1 — Backend conventions**

| ID | Feature | Priority | Status |
| -- | ------- | -------- | ------ |
| 001 | [Controller Conventions](001-controller-conventions.md) — Align resource mappings, authorization annotations, and service access. | High | Draft |
| 002 | [Request Handling](002-request-handling.md) — Parse pagination and filters at the HTTP boundary and pass typed queries to services. | High | Draft |
| 003 | [Incident Input](003-incident-input.md) — Parse incident changes once and preserve the distinction between omitted fields and explicit nulls. | High | Draft |

**Phase 2 — Domain responsibilities**

| ID | Feature | Priority | Status |
| -- | ------- | -------- | ------ |
| 004 | [Access Control](004-access-control.md) — Share the project-wide incident read check across incidents and investigations. | High | Draft |
| 005 | [Model Availability](005-model-availability.md) — Centralize the rules for calling a model from project chat and investigations. | High | Draft |
| 006 | [Investigation Services](006-investigation-services.md) — Separate message handling from session management and shared access checks. | High | Draft |

**Phase 3 — Tool foundation**

| ID | Feature | Priority | Status |
| -- | ------- | -------- | ------ |
| 007 | [Tool Registry](007-tool-registry.md) — Unify tool input definitions and validation, and separate registration from catalog queries. | High | Draft |

**Phase 4 — Maintainability**

| ID | Feature | Priority | Status |
| -- | ------- | -------- | ------ |
| 008 | [Logging](008-logging.md) — Make key access management and incident state changes traceable without exposing sensitive data. | Medium | Draft |
| 009 | [Test Maintainability](009-test-maintainability.md) — Share repeated test setup and cover business decisions in isolation. | Medium | Draft |

## Out of Scope

- Product features, API changes, and database schema changes.
- Bug fixes. Investigate stream cancellation during checkpoint writes and authentication failure logging separately.

## Release Criteria

- [ ] Every listed item is Done.
- [ ] The full backend verification suite passes.
- [ ] The affected end-to-end workflows pass against the real backend.

## Open Questions

None
