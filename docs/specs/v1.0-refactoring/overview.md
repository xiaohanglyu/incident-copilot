# Refactoring v1.0 - Backend and Frontend

## Goal

Align backend and frontend code with current conventions while preserving documented behavior.

## Features

The backend and frontend tracks can run in parallel. Follow the listed order within each track.
Keep each change small enough to review with its tests in one pull request.
Link each spec when drafted. Mark an item Done after verifying its acceptance criteria.

### Backend track

**Phase 1 — Backend conventions**

| ID | Feature | Priority | Status |
| -- | ------- | -------- |--------|
| 001 | [Controller Conventions](001-controller-conventions.md) — Align resource mappings, authorization annotations, and service access. | High | Done   |
| 002 | [Request Handling](002-request-handling.md) — Parse pagination and filters at the HTTP boundary and pass typed queries to services. | High | Done  |
| 003 | [Incident Input](003-incident-input.md) — Parse incident changes once and preserve the distinction between omitted fields and explicit nulls. | High | Done  |

**Phase 2 — Domain responsibilities**

| ID | Feature | Priority | Status |
| -- | ------- | -------- | ------ |
| 004 | [Access Control](004-access-control.md) — Share the project-wide incident read check across incidents and investigations. | High | Done |
| 005 | [Model Callability](005-model-availability.md) — Centralize the rules for calling a model from project chat and investigations. | High | Done |
| 006 | [Investigation Services](006-investigation-services.md) — Separate message handling from session management and shared access checks. | High | Done |

**Phase 3 — Tool foundation**

| ID | Feature | Priority | Status |
| -- | ------- | -------- | ------ |
| 007 | [Tool Registry](007-tool-registry.md) — Unify tool input definitions and validation, and separate registration from catalog queries. | High | Done |

**Phase 4 — Maintainability**

| ID | Feature | Priority | Status |
| -- | ------- | -------- | ------ |
| 008 | [Logging](008-logging.md) — Make key access management and incident state changes traceable without exposing sensitive data. | Medium | Done |
| 009 | [Test Maintainability](009-test-maintainability.md) — Share repeated test setup and cover business decisions in isolation. | Medium | Done |

### Frontend track

Items 012 and 013 include fixes for the documented session isolation and refresh defects.
Add a regression test for each fix. Preserve behavior outside those scenarios.

| ID | Feature | Priority | Status |
| -- | ------- | -------- | ------ |
| 012 | [Investigation Session Isolation](012-investigation-session-isolation.md) — Keep drafts and late replies in their originating session. | High | Done |
| 011 | [List Query Keys](011-list-query-keys.md) — Share list key construction while preserving scoped cache invalidation. | Low | Done |
| 013 | [Investigation Session Refresh](013-investigation-session-refresh.md) — Decouple session edits from background reads and recover from failed or stale reads. | High | Done |
| 010 | [Frontend Logging](010-frontend-logging.md) — Trace user actions and request outcomes without exposing private data. | Medium | Done |
| 014 | [Test Model Listener Cleanup](014-test-model-listener-cleanup.md) — Remove leftover listeners from the test model provider. | Low | Done |

## Out of Scope

- Product features, API changes, and database schema changes.

## Release Criteria

- [x] Every listed item is Done.
- [x] The full backend verification suite passes.
- [x] Frontend type checking passes.
- [x] The frontend production build succeeds.
- [x] Frontend unit tests pass.
- [x] Controlled Playwright tests pass.
- [x] The affected end-to-end workflows pass against the real backend.

## Open Questions

None
