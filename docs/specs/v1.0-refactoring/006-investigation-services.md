# 006 - Investigation Services

## Goal

Let session management and message handling share investigation rules without depending on each other’s internal helpers.

## Problems

- Session management calls chat methods to read and lock incidents, check models, and build session views.
- The first message can start an investigation and create a session in the same transaction, making service boundaries easy to change accidentally.

## Requirements

- Keep session creation, retrieval, renaming, and model changes with session management.
- Keep message admission and history retrieval with chat.
- Use the same access checks and incident locking rules from both workflows.
- Use one session view mapping for default, list, and individual session responses.
- Keep reply generation and persistence separate from admission.

## Constraints

- Preserve lock order, optimistic version checks, and transaction boundaries.
- Commit admission before contacting the provider.
- Keep JSON and streaming delivery, checkpoint timing, and terminal reply behavior unchanged.
- Preserve session isolation and the rules for including earlier turns in model context.

## Acceptance Criteria

- [ ] Session management no longer calls chat helpers for access, locking, model checks, or view mapping.
- [ ] A first send on an OPEN incident starts the investigation and records one status event.
- [ ] The default session and first message pair commit together.
- [ ] Concurrent first sends create at most one default session.
- [ ] A rejected admission leaves no partial session, message pair, or incident transition.
- [ ] A stale session version returns 409 without invoking the model.
- [ ] A pending reply blocks another send and a model change in that session.
- [ ] A pending reply in one session does not block a send in another eligible session.
- [ ] A provider failure leaves the admitted turn visible with a failed reply.
- [ ] Existing JSON, streaming, and context isolation tests pass.
