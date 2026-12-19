# 008 - Logging

## Goal

Make access administration and incident state changes traceable without exposing private request content.

## Problems

- User, project, and incident administration lack consistent operation and outcome logs.
- A database write can succeed before a later step rolls the transaction back.

## Requirements

- Log the start and completion of key service operations at DEBUG.
- Record user status and global role changes, project status changes, and membership changes.
- Record incident creation and status transitions, including a start triggered by the first message.
- Include the actor ID, relevant resource IDs, and the operation outcome.
- Distinguish committed changes from attempted or rejected operations.

## Constraints

- Keep existing control flow and transaction boundaries.
- Never log credentials, tokens, personal details, request bodies, incident text, reasons, or chat content.
- Avoid duplicate exception logging.
- Keep authentication failure handling and persisted incident events unchanged.

## Acceptance Criteria

- [ ] Captured DEBUG logs identify the start and completion of a successful administrative operation.
- [ ] A user status change identifies the actor and affected account.
- [ ] A membership change identifies the project and affected user.
- [ ] A committed incident transition identifies the incident and its previous and new statuses.
- [ ] Starting an investigation by message produces one transition log.
- [ ] A rejected or rolled-back change produces no committed-success log.
- [ ] Log capture tests verify that distinctive private input values are absent from both successful and failed operations.
