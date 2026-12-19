# 010 - Investigation Session Management

## Goal

Let the investigator explore independent lines of inquiry within one incident and choose a model for each conversation.

## Requirements

- Show the default conversation from 009 alongside additional sessions.
- Place New Chat, the session selector, and the model selector in the incident workspace.
- Allow first Send without requiring New Chat when no sessions exist.
- Let New Chat create an empty session with a selected model and an optional title.
- Open the new session after confirmation.
- Distinguish duplicate titles by creation time and a short ID.
- Support inline renaming, including the default chat.
- Link to the selected session through the incident page's `sessionId` query parameter.
- Open the default conversation when the parameter is absent.
- Restore the selected session's own messages and saved model on navigation.
- Load all pages of available model choices through the project model list.
- Show an unavailable model by ID until the investigator selects a replacement.
- Apply a model change to future turns only.
- Label previous assistant messages with the model used for each reply.
- Keep read-only sessions navigable on phones and desktops.

**HTTP API**

Prefix routes with `/api/v1/projects/{projectId}/incidents/{incidentId}`.
Use the session representation from 009, authenticated JSON requests, and CSRF protection for writes.

| Method | Path | Input | Success |
|---|---|---|---|
| GET | `/investigation-sessions` | `page`, `size` | 200 with a page of sessions |
| POST | `/investigation-sessions` | Nonblank `modelId`, optional `title` | 201 with the new session |
| GET | `/investigation-sessions/{sessionId}` | None | 200 with the selected session |
| PATCH | `/investigation-sessions/{sessionId}` | Expected `version` and exactly one nonblank field, `title` or `modelId` | 200 with the updated session |

- Filter by authorized project and incident before counting or paging.
- Sort by `createdAt` descending, then `id` ascending.
- Use zero-based pages with default size 10 and maximum 100.
- Default an omitted title to New Chat.
- Refresh the list after an uncertain creation result without automatically retrying.

## Constraints

| Operation | Permission | Scope |
|---|---|---|
| List or open | `VIEW_INVESTIGATION_HISTORY` | Admins across projects, project owners in their projects, on-call engineers on assigned incidents |
| New Chat | `START_INVESTIGATION` | Assigned investigator only |
| Rename or change model | `CONTINUE_INVESTIGATION` | Assigned investigator only |

- Stakeholder grants never expose session metadata.
- Disabled projects allow only admin reads.
- Allow New Chat, renaming, and model changes only in `INVESTIGATING`.
- In `OPEN`, use the first-send flow from 009 without creating an empty chat.
- Reuse the session and message tables from 009.
- If New Chat creates the first session, make it the default under the same incident lock as first Send.
- Keep messages and summaries isolated by session.
- Keep evidence, remediation actions, and the timeline on the incident.
- Session management operations never invoke a provider.
- Finish or stop the active reply before changing chats in the workspace.
- Ignore late responses belonging to a different session.
- Validate model availability on creation and model change.
- Serialize model changes with send admission and recheck the session version.
- Increment the session version on each edit without changing the incident version.
- Exclude session deletion, reassignment, and transfers between incidents.

Return `ApiError` with the request ID. Rejected edits leave the session unchanged.

| Scenario | Response |
|---|---|
| Invalid body or pagination | 400 |
| Expired login | 401 |
| Missing permission or invalid CSRF token | 403 |
| Session outside the authorized incident | 404 |
| Unknown model submitted | 404 `MODEL_NOT_FOUND` |
| Unavailable model submitted | 409 `MODEL_UNAVAILABLE` |
| Stale version, read-only incident, or model change during generation | 409 and refresh the selected session |

## Acceptance Criteria

- [ ] The original default conversation retains its ID and messages after upgrade.
- [ ] Two New Chat actions produce distinct sessions under the same incident.
- [ ] A new chat's first request contains no messages or summaries from another session.
- [ ] Renaming a chat survives reload without changing the model.
- [ ] A direct link restores the selected conversation after sign-in.
- [ ] A project owner can inspect a teammate's chat but cannot rename it.
- [ ] A shared incident grant exposes no session titles to a stakeholder.
- [ ] A session ID from a different incident returns 404 under an otherwise authorized path.
- [ ] Switching models preserves prior model labels and conversation history.
- [ ] The next turn uses the replacement model.
- [ ] Changing one session's model leaves every other selection unchanged.
- [ ] A concurrent model change cannot redirect a stale send to a different model.
- [ ] A pending streamed reply blocks a model change in that session.
- [ ] An empty registry leaves existing sessions readable.
- [ ] Resolved, closed, and cancelled incidents reject session edits.
- [ ] Reopening restores write access to the investigator's existing sessions.
