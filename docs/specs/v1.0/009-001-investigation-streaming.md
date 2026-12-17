# 009-001 - Investigation Streaming

## Background

Long replies can keep an investigator waiting. A stopped or interrupted reply
must remain distinguishable from a complete answer after reload.

## Goal

Let the investigator read a reply as it arrives, stop generation, and retain partial output safely.

## Non-Goals

- Changing the default JSON response or introducing another conversation store.
- Resuming a provider stream or automatically replaying a prompt.

## Requirements

### Functional Requirements

- Offer streaming and complete replies in the investigation workspace.
- Append streamed text in arrival order.
- Show Stop while a streamed reply is pending.
- Label incomplete replies with their outcome after reload.
- Allow a fresh Send after the pending reply reaches a terminal state.

### Non-Functional Requirements

- Apply the same authorization, turn admission, and history rules in both response modes.
- Bound the entire stream by the invocation deadline.
- Ignore output from a previous request after navigation or access loss.

## Constraints

- Only the assigned investigator may stop their generation.
- Interrupt delivery when the incident leaves `INVESTIGATING` or the caller loses access.
- Keep incomplete text visible to authorized readers and exclude its entire turn from model context.

## Proposed Design

**HTTP API**

Prefix routes with `/api/v1/projects/{projectId}/incidents/{incidentId}/investigation-sessions`.
Keep the JSON request bodies and default JSON responses from 009.
Use content negotiation for both first Send and follow-ups.

| Method | Path | Accept | Success |
|---|---|---|---|
| POST | `/default/messages` | `text/event-stream` | Start the default chat and stream UTF-8 SSE frames |
| POST | `/{sessionId}/messages` | `text/event-stream` | Stream UTF-8 SSE frames in the existing session |

| Event | Data | Client behavior |
|---|---|---|
| `delta` | `{"text":"..."}` | Append once to the pending reply |
| `done` | `{}` | Refresh the saved reply |
| `error` | Safe `ApiError` | End the stream and refresh history |

**Persistence and cancellation**

- Use the pending assistant row from 009 for the entire stream.
- Checkpoint accumulated text before emitting each batch of deltas.
- Send `done` only after the complete reply commits.
- Stop aborts the Fetch request. Cancel upstream work on disconnect.
- Use a conditional update from `PENDING` so only one terminal outcome wins.
- Reload history after an ambiguous disconnect. The stored outcome takes precedence.

| Current status | Trigger | Final status |
|---|---|---|
| `PENDING` | Provider finishes successfully | `COMPLETE` |
| `PENDING` | Stop, disconnect, or loss of write eligibility | `INTERRUPTED` |
| `PENDING` | Provider error or deadline expiry | `FAILED` |

## Failure Handling

| Scenario | Expected Behavior |
|---|---|
| Failure before committing the stream | Return the HTTP status and JSON error from 009 |
| Provider failure or timeout after streaming starts | Retain saved text and emit one terminal `error` if connected |
| Stream ends without a terminal event | Show an interruption until the stored outcome is known |
| Server restart during generation | Preserve the last checkpoint and expire the abandoned reply at its deadline |
| Final write fails | Do not emit `done`. Reconcile with persisted history. |

## Acceptance Criteria

- [ ] A caller omitting the streaming header still receives the complete JSON response.
- [ ] Stopping the first accepted stream leaves the incident `INVESTIGATING` with one start event.
- [ ] With a delayed provider, the first delta appears before the reply finishes.
- [ ] Reloading a completed stream shows one assistant message without duplicated text.
- [ ] Stopping before the first delta releases the pending turn after disconnect handling.
- [ ] Stopping after a delta preserves the partial text after reload.
- [ ] A late delta cannot overwrite a terminal reply.
- [ ] A timed-out stream allows another Send.
- [ ] The next request excludes the prompt and partial reply of an interrupted turn.
- [ ] A crash after a checkpoint leaves that text available after restart.
- [ ] Losing access clears the displayed conversation.

## Open Questions

None

## References

- [Investigation Chat](009-investigation-chat.md#proposed-design)
- [Project Chat stream format](007-model-invocation-and-project-chat.md#proposed-design)
