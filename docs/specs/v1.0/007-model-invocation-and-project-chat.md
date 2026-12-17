# 007 - Model Invocation + Project Chat

## Background

For example, a stakeholder can paste a published update and ask for a
plain-language explanation. If they ask “How is this project doing?”
without supplying an update, the model has no project data to consult.
Make this limitation visible before they send a prompt.

## Goal

Any member of an active project can select a model, ask a question, and
read or stop the reply on a phone or desktop. Each Send starts a new
request. The project determines who can send it. The model receives only
the text the user submits.

## Non-Goals

- Project Chat neither saves messages nor creates incidents or investigation sessions.
- 009 adds persistent investigation conversations.
- 011 records call metadata and usage. 
- 012 adds input budgeting. 
- Project data retrieval and multi-turn。
- Project Chat remain outside 007.

## Requirements

### Functional Requirements

- Apply [003 project access](003-access-management.md#32-permission-matrix)
  on every model list and message request. Require `VIEW_PROJECT` and an
  active project. Admins can use any active project. Project owners,
  on-call engineers, and stakeholders can use their own active projects.
  No incident grant is required. Disabled projects block chat for everyone.
- Read available models from the [006 registry](006-model-registry.md).
  Recheck availability on Send. Never substitute a different model.
  Keep the full registry endpoints restricted to admins.

Use the [shared shell](004-frontend-foundation.md), [project access
controls](005-access-management-ui.md), shared API client, and TanStack
Query. Show **Project Chat** in the selected active project's navigation.

- Show the project name, a model selector with access to all pages, a
  multiline prompt, a streaming toggle, and Send. Distinguish duplicate
  display names by ID. Show loading, retryable list errors, and an empty
  state when no model is available.
- Explain that each prompt goes to the selected model without project
  data or previous messages. Disable Send without a selection, for blank
  input, and while a request is pending.
- Replace the previous answer on Send. Show progress and Stop in either
  mode. Render model text safely. Preserve partial text on cancellation,
  timeout, or interruption and label it incomplete. An unexpected end
  without a terminal event is an interruption. Never replay a prompt
  automatically. Allow an explicit new Send after any terminal state.
- Stop aborts the active request. On navigation away, project change,
  logout, or session expiry, abort the request and clear the prompt,
  selection, and reply. Ignore late events from previous requests.
  Reloading the page must not restore conversation content.

### Non-Functional Requirements

- Apply a configurable finite deadline to the entire invocation, including
  stream consumption. On timeout or detected client disconnect, cancel
  upstream work, release resources, and discard late output. A provider
  may continue processing after the client disconnects.
- Keep prompts, replies, secrets, and raw provider payloads out of logs,
  traces, and error details.

## Constraints

- Resolve the user ID from the authenticated session and the project ID
  from the authorized path. Associate both with the call on the server.
  Never accept a caller-supplied identity or send these IDs to the model.
- Chat grants no access to incidents, investigation history, tools, or
  configuration. Future project data retrieval must enforce the caller's
  existing record-level permissions, including sharing and publication rules.
- Send exactly one user message. Disable chat memory, tool execution,
  automatic retries, and fallback. No provider call occurs on failed
  validation or authorization.

## Proposed Design

Use Spring AI for both response modes. Resolve the selected model's
provider URL, credential, provider-facing model name, and output limit
from 006. Support credentialed and keyless OpenAI-compatible endpoints.
Keep the application usable when the registry is empty.

**HTTP API**

Prefix both routes with `/api/v1/projects/{projectId}`. Use the existing
session, CSRF protection on POST, `X-Request-ID`, and `Cache-Control: no-store`.
Check access before revealing project or model details.

| Method | Path | Success |
|---|---|---|
| GET | `/models` | 200 with a page of available models |
| POST | `/chat/messages` | 200 with one JSON reply or an SSE stream |

Filter available models before paging, sort by stable ID, and follow
[003 pagination](003-access-management.md#61-lists) with zero-based pages,
default size 10, and maximum 100. Each item contains only `id` and
`displayName`. Listing models never contacts a provider.

**Send a prompt**

Both modes accept the same JSON body. Require a nonblank `modelId` and
a nonblank `prompt`. Preserve the submitted text, including line breaks.
The client cannot supply history, system instructions, tools, provider
settings, or credentials as request fields.

```json
{
  "modelId": "primary-chat",
  "prompt": "Explain this update in plain language: Request latency has recovered."
}
```

With `Accept: application/json` (default), return the complete reply.

```json
{"text":"Requests are back to their usual speed."}
```

**Stream a reply**

With `Accept: text/event-stream`, stream the POST response through Fetch.
Use UTF-8 SSE frames with JSON data. Append each `delta.text` in order.
A successful stream ends with one `done` event.

```text
event: delta
data: {"text":"Requests are back"}

event: delta
data: {"text":" to their usual speed."}

event: done
data: {}

```

## Failure Handling

Before committing the response, return failures as JSON
[ApiError](001-backend-foundation.md) with the appropriate HTTP status.
After streaming begins, send one terminal `error` event containing the
same safe error body and close the stream without `done`.

```text
event: error
data: {"code":"MODEL_TIMEOUT","message":"The model timed out.","requestId":"req-7"}

```

| Scenario | Expected Behavior |
| -------- | ----------------- |
| Invalid pagination, malformed body, or missing or blank input | 400 `INVALID_REQUEST` |
| Session, CSRF, access, or project lookup failure | 401, 403, 404 [003 errors](003-access-management.md#7-failure-handling) |
| Disabled project | 403 `FORBIDDEN` |
| Unknown model ID | 404 `MODEL_NOT_FOUND` |
| Known model or provider disabled, or required credential missing | 409 `MODEL_UNAVAILABLE` |
| Provider rejection, connection failure, or invalid response | 502 `MODEL_PROVIDER_ERROR` |
| Model request exceeded its deadline | 504 `MODEL_TIMEOUT` |

## Acceptance Criteria

- [ ] Each project role can send a prompt. A stakeholder without an
      incident grant can chat but cannot read the admin registry or
      participate in an investigation.
- [ ] Anonymous, unauthorized, disabled-project, and invalid CSRF requests
      fail before provider access. Removing membership blocks the next send.
- [ ] The selector exposes only available IDs and display names across
      pages. Stale selections fail without fallback.
- [ ] The selected provider receives the configured model name and only
      the current prompt, even on a second send. The server associates
      the correct project and user with each invocation.
- [ ] Standard and streamed replies reproduce the same controlled text.
      Split UTF-8 characters and SSE frames across network reads work.
- [ ] Stop, timeout, provider failure before or after the first delta,
      and unexpected disconnect leave the UI ready for another request.
      No cancellation or reconnect duplicates a call.
- [ ] Switching projects or signing out during generation clears the
      previous content. Late output cannot appear in the next view.
- [ ] Synthetic secrets and chat content stay out of logs and traces.
      Provider errors expose only safe details and a matching request ID.

Follow the [testing guide](../../testing.md). Unit test routing and request
validation. Use backend integration tests with a controlled provider for
access, payloads, cancellation, deadlines, and both response modes. Add
shared Postman checks for model listing, sending, and failures. Use Vitest
and controlled Playwright for UI states, stream parsing, and the
[004 viewports](004-frontend-foundation.md#responsive-behavior). Exercise
Keycloak sign-in, stakeholder chat, and project isolation in live Playwright
with a test provider. Automated tests require no live model credentials.
Verify a configured provider separately through Project Chat.

## Open Questions

None recorded.

## References

[Phase 1 — Model Foundation](overview.md#features)
