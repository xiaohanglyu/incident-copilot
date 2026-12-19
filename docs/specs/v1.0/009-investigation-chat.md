# 009 - Investigation Chat

## Background

An investigator asks why checkout requests time out, then asks what to check next.
The second request needs the first exchange, even after a restart.

## Goal

Let the assigned investigator send follow-up questions and resume a saved conversation from the incident page.

## Non-Goals

- Streaming, Stop, and partial reply recovery.
- Additional sessions, renaming, and model changes.
- Invocation traces, token budgeting, incident context assembly, and compaction.
- Tool execution and status changes beyond starting an investigation.

## Requirements

### Functional Requirements

- Show one default conversation in the investigation workspace.
- Let the investigator select an available model before the first Send.
- Create the default session on first Send without a separate creation step.
- Show the complete reply with its model ID.
- Restore the saved selection and conversation after sign-in, reload, or restart.
- Keep history readable when the selected model becomes unavailable.

### Non-Functional Requirements

- Recheck access on every request, including direct links.
- Keep manual incident controls usable when chat is unavailable.
- Support phones and desktops.
- Keep prompts, replies, and credentials out of logs and errors.

## Constraints

| Operation | Permission | Admin | Project owner | On-call engineer | Stakeholder |
|---|---|---|---|---|---|
| Read conversation | `VIEW_INVESTIGATION_HISTORY` | All incidents | Project incidents | Assigned incidents | No |
| First Send without a session | `START_INVESTIGATION` and `CONTINUE_INVESTIGATION` | Assigned incidents | Assigned incidents | Assigned incidents | No |
| Send in an existing session | `CONTINUE_INVESTIGATION` | Assigned incidents | Assigned incidents | Assigned incidents | No |

Only admins can read disabled projects. Disabled projects reject all writes.
Derive session access from the incident without a separate session state machine.

| Incident status | Behavior for authorized users |
|---|---|
| `OPEN` | The assigned investigator can select a model and send the first message to start investigating. |
| `INVESTIGATING` | Allow creation, reads, and sends according to the permission table. |
| `RESOLVED` | Read-only until Reopen restores the original conversation. |
| `CLOSED` | Read-only. |
| `CANCELLED` | Read-only. |

## Proposed Design

**First send and resume**

- Load the default session on entry. A read never creates a session.
- Reuse the paginated project model list from 007.
- In `OPEN`, label the submit action Send and Start Investigation.
- Submit the first prompt and model selection together when no default session exists.
- Refresh the incident header, timeline, and default session after the first accepted send.
- Keep the draft on failure. Never retry a prompt automatically.
- Show the newest page in chronological order and load older messages above it.
- Scope TanStack Query keys to project, incident, and session.
- Clear protected data on project change, logout, or access loss.

**Storage**

Use a Flyway migration with database-generated UUID v7 keys and server timestamps.

| Table | Fields |
|---|---|
| `investigation_session` | `id`, `incident_id`, `is_default`, `title`, `model_id`, `created_by`, `created_at`, `updated_at`, `version` |
| `investigation_message` | `id`, `session_id`, `sequence`, `role`, `content`, `status`, `model_id`, `created_at`, `updated_at` |

- Reference the incident, authenticated creator, and parent session with foreign keys.
- Allow multiple sessions per incident with at most one default. Enforce this with a partial unique index on `incident_id` where `is_default` is true.
- Set the default title to Investigation.
- Enforce unique `(session_id, sequence)` pairs.
- Record the actual model ID on each assistant message.

**Turn processing**

- Lock the incident before creating the default session or admitting a send.
- Recheck permissions, model availability, and the expected incident or session version in the transaction.
- Starting from `OPEN` also requires `MANAGE_INCIDENT_STATUS`.
- Use the 008 transition to enter `INVESTIGATING`, increment the incident version, and record one status event under the sender's identity.
- If already `INVESTIGATING`, skip the status change and event.
- Commit any transition, the new default session, and the first message pair together.
- A rejected send leaves the incident and conversation unchanged.
- Admit at most one pending reply per session.
- Each message pair consists of a complete user message and a pending assistant message.
- Contact the provider only after commit. A failed reply never reverses the start of investigation.
- Send all completed pairs from this session in sequence, followed by the new prompt.
- Exclude both messages from any incomplete pair.
- Reuse the complete-response adapter and finite deadline from 007.
- Commit the reply before returning it. Reject late writes to a terminal message.

| Assistant status | Trigger | Result |
|---|---|---|
| `PENDING` | Complete response while authorized | `COMPLETE` |
| `PENDING` | Provider error or expired deadline | `FAILED` |
| `PENDING` | Loss of write access or investigation ends | `INTERRUPTED` |

Expire abandoned pending replies after the deadline, including after restart.

**HTTP API**

Prefix routes with `/api/v1/projects/{projectId}/incidents/{incidentId}/investigation-sessions`.
Resolve the session through both parent IDs. Use JSON, authenticated requests,
CSRF protection for writes, `X-Request-ID`, and `Cache-Control: no-store`.

| Method | Path | Input | Success |
|---|---|---|---|
| GET | `/default` | None | 200 with the session or 204 if absent |
| POST | `/default/messages` | Nonblank `modelId` and `prompt`, expected `incidentVersion` | 200 with the saved assistant message for the newly created default session |
| GET | `/{sessionId}/messages` | `page`, `size` | 200 with a page of messages |
| POST | `/{sessionId}/messages` | Nonblank `prompt` and expected session `version` | 200 with the saved assistant message |

- Return session fields `id`, `incidentId`, `title`, `isDefault`, `modelId`, `modelAvailable`, `createdBy`, `createdAt`, `updatedAt`, and `version`.
- Return message fields `id`, `sequence`, `role`, `content`, `status`, `modelId`, and `createdAt`.
- Page by descending sequence with zero-based pages, default size 10, and maximum 100.

## Failure Handling

Return `ApiError` with the request ID. Reject invalid requests before provider access.

| Scenario | Expected Behavior |
|---|---|
| Invalid input, pagination, or caller-supplied history | 400 |
| Missing or expired login | 401 |
| Insufficient permission or invalid CSRF token | 403 |
| Incident or session outside the authorized path | 404 without disclosing another scope |
| Unknown model on creation | 404 `MODEL_NOT_FOUND` |
| Unavailable selection or removed saved model on Send | 409 `MODEL_UNAVAILABLE` without fallback |
| Stale version, default already exists on first Send, pending reply, or ineligible status | 409 and refresh without replaying the prompt |
| Provider failure or timeout | 502 or 504 and allow another explicit Send |
| Lost response | Reload stored history before offering another Send |

## Acceptance Criteria

- [ ] Starting a manual investigation creates no session.
- [ ] Selecting a model or editing a draft leaves the incident `OPEN`.
- [ ] A rejected first prompt leaves no session or status event.
- [ ] First Send from `OPEN` records the sender and one transition to `INVESTIGATING`.
- [ ] Concurrent first sends create one default session and admit one prompt.
- [ ] First Send after manual start adds no second status event.
- [ ] A provider timeout after acceptance leaves the incident `INVESTIGATING`.
- [ ] A successful Send returns a complete JSON reply matching the stored message.
- [ ] A follow-up includes earlier completed turns in order.
- [ ] A failed turn contributes no messages to the next prompt.
- [ ] A restart restores the selected model and history without a provider call.
- [ ] An expired pending reply no longer blocks Send.
- [ ] A project owner can read a teammate's chat but cannot send on their behalf.
- [ ] A shared incident grant gives a stakeholder no access to messages.
- [ ] A session ID from another incident cannot be used to send.
- [ ] The server rejects sends for resolved, closed, and cancelled incidents.
- [ ] Reopen lets the investigator continue the original conversation.
- [ ] Removing a model leaves its history readable.

## Open Questions

None

## References

- [Access permissions](003-access-management.md#32-permission-matrix)
- [Model invocation](007-model-invocation-and-project-chat.md)
- [Incident lifecycle](008-incident-management.md#constraints)
