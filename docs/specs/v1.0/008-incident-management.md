# 008 - Incident Management

## Background

Engineers need to report an incident before they know its cause or which services it affects.

## Goal

Let project teams track an incident from the first report through closure.

## Non-Goals

- Investigation sessions, AI chat, and evidence timelines.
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
- Show only valid next statuses.
- Require an authorized person to confirm resolution.
- Show each status change in order with the old status, new status, actor, and server time.

### Non-Functional Requirements

- Check session permissions on every request, including direct links.
- Restrict results to authorized incidents before searching, filtering, counting, or paging.
- Save each change and its timeline event in one transaction.
- Reject stale updates without overwriting newer changes.
- Support phones and desktops. Show status and severity in text as well as color.
- Clear project data on project change, logout, or session expiry.

## Constraints

- An incident cannot move to another project.
- The creator remains the sole investigator.
- Finding the cause in another project does not change access rights.
- Disabled projects are read-only for admins and inaccessible to everyone else.
- Permission to change status grants no investigation or approval rights.

| Action | Admin | Project owner | On-call engineer | Stakeholder |
|---|---|---|---|---|
| Create (`CREATE_INCIDENT`) | All projects | Their projects | Their projects | No |
| View (`VIEW_INCIDENT`) | All incidents | Project incidents | Project incidents | Explicitly shared summaries only |
| Change status (`MANAGE_INCIDENT_STATUS`) | All incidents | Project incidents | Assigned incidents only | No |

Stakeholder summaries exclude internal events and free-text reports. Without an explicit grant, a stakeholder sees no incidents.

The server rejects any transition outside this table, including a change to the current status.

| Current status | Allowed next statuses |
|---|---|
| `OPEN` | `INVESTIGATING` |
| `INVESTIGATING` | `MITIGATING`, `RESOLVED` |
| `MITIGATING` | `MONITORING`, `INVESTIGATING` |
| `MONITORING` | `RESOLVED`, `INVESTIGATING` |
| `RESOLVED` | `INVESTIGATING`, `CLOSED` after postmortem review |
| `CLOSED` | None |

## Proposed Design

**Storage**

- Add both tables in a new Flyway migration after the PostgreSQL 18 upgrade.
- Generate UUID v7 keys in PostgreSQL. Keep existing UUID v4 user and project references valid.
- Use the full incident UUID in URLs and foreign keys.

| Table | Fields |
|---|---|
| `incidents` | `id`, `incident_number`, `project_id`, `title`, `description`, `severity`, `status`, `affected_services`, `symptoms`, `occurred_at`, `additional_context`, `created_by`, `investigator_id`, `created_at`, `updated_at`, `version` |
| `incident_events` | `id`, `incident_id`, `version`, `event_type`, `actor_id`, `previous_status`, `new_status`, `created_at` |

- Append one immutable event per version. Enforce uniqueness on `(incident_id, version)`.
- Order events by version. Creation has no previous status.
- Record the actor and time of detail edits without recording a status change.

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
| Change status | Require the target `status` and expected `version`. |

- Derive the project, creator, investigator, incident number, and initial status on the server.
- Return `id`, `incidentNumber`, and `version` with the incident.
- Apply status management permissions to detail edits, pending confirmation.
- Check the current version and status atomically on update.
- Match `query` against the exact incident number or a case-insensitive title substring.
- Combine `query`, `status`, `severity`, and `investigatorId` with AND.
- Sort incidents by `createdAt` descending, then `id`.
- Paginate incidents and events with zero-based pages, default size 10, and maximum size 100.

**User interface**

- Provide an incident list, a creation form, and a linkable details page.
- Use the shared API client and scope TanStack Query keys to the project.
- Show loading, empty, no-match, access-denied, and retryable error states.
- Keep form input after validation errors. Open the incident after creation.
- Refresh the list, details, and timeline after each successful change.

## Failure Handling

Check access before revealing incident details. Return `ApiError` with the request ID.

| Scenario | Expected Behavior |
| -------- | ----------------- |
| Invalid input, filters, pagination, or protected fields | 400 with safe validation details |
| Missing or expired session | 401 |
| Missing permission, invalid CSRF token, or write to a disabled project | 403 with no changes |
| Incident absent from the authorized project | 404 without disclosing other projects |
| Invalid transition or missing postmortem review for closure | 409 with no changes |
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
- [ ] Detail edits preserve incident identity and assignment.
- [ ] A stale edit or failed event write leaves the incident and history unchanged.
- [ ] Every allowed transition succeeds when its conditions are met. All others fail.
- [ ] Two concurrent updates to the same version produce one change and one event.
- [ ] Phone and desktop users can create, find, inspect, and update incidents without a model.
- [ ] The timeline still shows status changes after reload.

**Verification**

- Unit test validation and status transitions.
- Integration test migrations, number collisions, transactions, access, and pagination.
- Add shared Postman checks for the API.
- Use Vitest and controlled Playwright for form and list states.
- Use separate users in live Playwright to verify creation, status updates, and cross-project denials.

## Open Questions

- [ ] Should the incident number use the proposed UUID-derived format?
- [ ] Should severity range from `SEV1` to `SEV4`? What does each level mean?
- [ ] Should users enter affected services as free text?
- [ ] Should editing details require the same permission as changing status?
- [ ] Which fields remain editable after resolution or closure?
- [ ] How should users confirm postmortem review before review tooling is available?
- [ ] Should users be able to reopen a closed incident?

## References

- [Permission matrix](003-access-management.md#32-permission-matrix)
- [Database conventions](../../database.md)
- [Testing guide](../../testing.md)
