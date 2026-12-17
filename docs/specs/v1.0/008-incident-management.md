# 008 - Incident Management

## Background

Engineers often report an incident before they know its cause or which services it affects.
A single investigation can involve several attempts to restore service and verify recovery.

## Goal

Let project teams manage incidents from initial report through closure without requiring an AI model.

## Non-Goals

- Investigation chat (009), streaming (009-001), and session management (010).
- Progress indicators and a combined investigation timeline (024).
- Remediation approvals, execution, and recovery checks (031–034).
- Ticket import, stakeholder publishing, and postmortem review.
- Project transfers, reassignment, and multiple investigators.
- Cross-project correlation and incident deletion.

## Requirements

### Functional Requirements

- Create an incident manually in an active project.
- Accept reports with an unknown service or occurrence time.
- Set the initial status to `OPEN` and record creation as the first event.
- Search by incident number or title.
- Filter by status, severity, and investigator.
- Show the project, incident number, title, severity, status, investigator, and reported details.
- Let authorized users correct details without changing the status.
- Offer lifecycle actions in the incident header based on status and permissions.
- Require an authorized user to confirm recovery, even when service recovers without intervention.
- Preserve the original incident and its history when a user reopens it.
- Show who changed the status, when, and which transition occurred.

### Non-Functional Requirements

- Check session permissions on every request, including direct links.
- Restrict results to authorized incidents before searching, filtering, counting, or paging.
- Save each change and its timeline event in one transaction.
- Reject stale updates without overwriting newer changes.
- Support phones and desktops. Show status and severity in text as well as color.
- Clear project data on project change, logout, or session expiry.

## Constraints

**Lifecycle**

`OPEN` means the incident has been reported and assigned, but investigation has not started. The server accepts only the following transitions.

```mermaid
stateDiagram-v2
    [*] --> OPEN : Create
    OPEN --> INVESTIGATING : Start Investigation or first Send
    INVESTIGATING --> RESOLVED : Confirm Resolution
    RESOLVED --> INVESTIGATING : Reopen
    RESOLVED --> CLOSED : Close
    OPEN --> CANCELLED : Cancel
    INVESTIGATING --> CANCELLED : Cancel
    CLOSED --> [*]
    CANCELLED --> [*]
```

| Current status | Trigger | Next status | Condition |
|---|---|---|---|
| `OPEN` | Start Investigation or first Send | `INVESTIGATING` | Manual start needs no model. First Send requires the assigned investigator (009). |
| `INVESTIGATING` | Confirm Resolution | `RESOLVED` | A user confirms recovery |
| `RESOLVED` | Reopen | `INVESTIGATING` | A user supplies a nonblank reason |
| `RESOLVED` | Close | `CLOSED` | Postmortem review is complete for the current resolution |
| `OPEN` | Cancel | `CANCELLED` | Confirm cancellation with a reason |
| `INVESTIGATING` | Cancel | `CANCELLED` | Confirm with a reason before any remediation action starts execution |

- `INVESTIGATING` covers diagnosis, mitigation, and recovery checks in any order.
- Only the first accepted user message can start an investigation through chat. Model responses and remediation results never change status.
- Reopening invalidates any prior review for closure.
- `CLOSED` and `CANCELLED` are terminal.

**Cancellation**

- Use Cancel for false alarms, duplicate reports, or incidents created by mistake.
- Use Confirm Resolution when a real incident recovers on its own.
- Cancellation preserves the incident history without requiring a postmortem.
- In 008, proposals and approvals alone do not block cancellation.
- Once any remediation action starts execution, reject cancellation regardless of its outcome.
- Phase 6 of the MVP extends this rule to allow cancellation after remediation review.

**Access**

- Each incident stays in its original project, even if the cause lies elsewhere.
- The creator remains the sole investigator.
- Disabled projects are read-only for admins and inaccessible to everyone else.

| Action | Admin | Project owner | On-call engineer | Stakeholder |
|---|---|---|---|---|
| Create (`CREATE_INCIDENT`) | All projects | Their projects | Their projects | No |
| View (`VIEW_INCIDENT`) | All incidents | Project incidents | Project incidents | Explicitly shared summaries only |
| Edit details or change status (`MANAGE_INCIDENT_STATUS`) | All incidents | Project incidents | Assigned incidents only | No |

- Allow detail edits only in `OPEN` and `INVESTIGATING`.
- The Start Investigation button changes only the incident status. It creates no AI session and grants no investigation or approval rights.
- Only the assigned investigator may direct the investigation under `START_INVESTIGATION` or `CONTINUE_INVESTIGATION`.
- Stakeholder summaries exclude internal events, free-text reports, conversations, and evidence.

## Proposed Design

**Incident workspace**

Open the incident details page after creation. Support direct links to the same page.

| Area | Behavior |
|---|---|
| Incident list | Show search, filters, paginated results, and New Incident for authorized users. |
| Header | Show the incident number, severity, status, and title. Place Edit and permitted lifecycle actions on the right. |
| Left column | Reserve the workspace for New Chat, session selection, and the current conversation. Keep manual controls usable when the workspace is unavailable. |
| Right column | Show reported details and the investigator above the incident timeline. |
| Phone | Keep actions in the header and stack the workspace, details, and timeline vertically. |

- In `OPEN`, offer manual start and explain that sending the first message also starts the investigation.
- In `INVESTIGATING`, the investigator can start a new chat or resume any existing session.
- In `RESOLVED`, `CLOSED`, and `CANCELLED`, show existing conversations read-only to authorized readers.
- Reopen preserves all sessions and their individual model selections.
- In `RESOLVED`, show Review Postmortem when available (037). Explain why Close is unavailable until review is confirmed.
- Ask for a reason when confirming Cancel.
- Keep incident events separate from conversation history and evidence.
- Show loading, empty, no-match, access-denied, and retryable error states.
- Keep form input after validation errors.
- Use the shared API client and scope TanStack Query keys to the project.
- Refresh the list, details, and timeline after each successful change.

**Storage**

- Add both tables in a new Flyway migration.
- Generate UUID v7 keys in PostgreSQL. Keep existing UUID v4 user and project references valid.
- Use the full incident UUID in URLs and foreign keys.

| Table | Fields |
|---|---|
| `incident` | `id`, `incident_number`, `project_id`, `title`, `description`, `severity`, `status`, `affected_services`, `symptoms`, `occurred_at`, `additional_context`, `created_by`, `investigator_id`, `created_at`, `updated_at`, `version` |
| `incident_event` | `id`, `incident_id`, `version`, `event_type`, `actor_id`, `previous_status`, `new_status`, `reason`, `created_at` |

- Append one immutable event per version. Enforce uniqueness on `(incident_id, version)`.
- Order events by version and use server timestamps.

| Event type | Recorded change |
|---|---|
| `CREATED` | No previous status, new status `OPEN` |
| `DETAILS_UPDATED` | Actor and time with no status transition |
| `STATUS_CHANGED` | Previous status, new status, and reason when supplied |

**Incident number**

- Encode the lowest 60 bits of the UUID v7 in Crockford Base32 as `INC-XXXX-XXXX-XXXX`.
- Enforce uniqueness within the database. Independent databases may generate the same number.
- Retry only number collisions, using a new UUID each time. Allow up to three retries.

**HTTP API**

Prefix routes with `/api/v1/projects/{projectId}`. Look up each incident by both IDs.
Use the existing session, CSRF, request ID, and JSON conventions. Return successful payloads directly.

| Method | Path | Success |
|---|---|---|
| POST | `/incidents` | 201 with the created incident |
| GET | `/incidents` | 200 with a page of summaries |
| GET | `/incidents/{incidentId}` | 200 with authorized details |
| PATCH | `/incidents/{incidentId}` | 200 with updated details |
| PATCH | `/incidents/{incidentId}/status` | 200 with the updated incident |
| GET | `/incidents/{incidentId}/timeline` | 200 with a page of authorized events |

| Request | Fields and behavior |
|---|---|
| Create | Require nonblank `title`, `description`, and `severity`. |
| Optional details | Accept `affectedServices` (string array), `symptoms`, `occurredAt` (UTC), and `additionalContext`. |
| Edit details | Accept only create fields and the expected `version`. Leave omitted fields unchanged. |
| Change status | Require the target `status` and expected `version`. Require a nonblank `reason` for Cancel and Reopen. Otherwise it is optional. |

- Derive the project, creator, investigator, incident number, and initial status on the server.
- Return `id`, `incidentNumber`, and `version` with the incident.
- Check the current version and status atomically on update.
- Match `query` against the exact incident number or a case-insensitive title substring.
- Combine `query`, `status`, `severity`, and `investigatorId` with AND.
- Sort incidents by `createdAt` descending, then `id`.
- Paginate incidents and events with zero-based pages, default size 10, and maximum size 100.
- Return the event type, actor, server time, version, and applicable status and reason fields in the timeline.

## Failure Handling

Check access before revealing incident details. Return `ApiError` with the request ID.

| Scenario | Expected Behavior |
| -------- | ----------------- |
| Invalid input, missing required reason, filters, pagination, or protected fields | 400 with safe validation details |
| Missing or expired session | 401 |
| Missing permission, invalid CSRF token, or write to a disabled project | 403 with no changes |
| Incident absent from the authorized project | 404 without disclosing other projects |
| Disallowed transition, edit outside `OPEN` or `INVESTIGATING`, or missing review for closure | 409 with no changes |
| Cancellation requested after remediation execution started | 409 with no changes |
| Stale version | 409 and offer to reload |
| Event write fails or number retries run out | Roll back the change and return a safe server error |

## Acceptance Criteria

- [ ] A user can report an incident without naming an affected service.
- [ ] Reloading preserves the number, creator, investigator, `OPEN` status, and single creation event.
- [ ] Combined search and filters return stable pages and correct totals for visible incidents only.
- [ ] Project boundaries hold for lists, details, edits, status changes, and timelines.
- [ ] A stakeholder without an incident grant sees no incidents.
- [ ] An on-call engineer can view a teammate's incident but cannot change its status.
- [ ] A project owner can change status without taking over the investigation.
- [ ] Detail edits preserve incident identity, assignment, and status.
- [ ] Resolved, closed, and cancelled incidents reject detail edits.
- [ ] Cancelling an open false alarm records the reason and ends the incident without a postmortem.
- [ ] Cancelling without a reason fails without adding an event.
- [ ] An approved action that has never started does not prevent cancellation.
- [ ] Cancellation returns 409 if any action is executing, has succeeded, or has failed.
- [ ] Cancelling preserves prior sessions and incident events.
- [ ] An approved action cannot start if cancellation commits first.
- [ ] A user can start investigation and confirm resolution without using AI or executing a remediation action.
- [ ] Reopening without a reason fails without appending an event.
- [ ] Reopening with a reason preserves earlier events and records the reason.
- [ ] A review from an earlier resolution cannot authorize closure after reopening.
- [ ] A reviewed, resolved incident can be closed.
- [ ] The API rejects every unlisted transition, including a change to the current status.
- [ ] A stale edit or failed event write leaves the incident and history unchanged.
- [ ] Two concurrent updates to the same version produce one change and one event.
- [ ] The header offers only authorized actions and explains any pending review requirement.
- [ ] Phone and desktop users can create, find, inspect, and update incidents without a model.
- [ ] Reloading shows the ordered timeline with actors, timestamps, and status changes.

**Verification**

- Unit test validation and status transitions.
- Integration test migrations, number collisions, transactions, access, and pagination.
- With 033, test concurrent cancellation and execution against the same incident.
- Add shared Postman checks for the API.
- Use Vitest and controlled Playwright for forms, lists, responsive layouts, and header actions.
- Use separate users in live Playwright to verify creation, status updates, and cross-project denials.

## Open Questions

- [ ] Should the incident number use the proposed UUID-derived format?
- [ ] Should severity range from `SEV1` to `SEV4`? What does each level mean?
- [ ] Should users enter affected services as free text?
- [ ] How should users confirm postmortem review before review tooling is available?

## References

- [Permission matrix](003-access-management.md#32-permission-matrix)
- [Database conventions](../../database.md)
- [Testing guide](../../testing.md)
