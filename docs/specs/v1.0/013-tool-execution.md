# 013 - Tool Execution

## Background

The tool catalog describes six built-in tools. Investigators need a way to verify
their inputs, results, and access limits without sending a chat message.

## Goal

Let the assigned investigator test one read-only tool in an investigation session and inspect its result.

## Non-Goals

- Autonomous tool selection, external tools, and write operations.
- Execution outside an investigation session.
- Browsing execution history or replaying stored requests.

## Requirements

### Functional Requirements

- Implement all six built-in tools using the input and result contracts in the Tool Registry.
- Offer **Test Tool** in project tool details for available read-only tools.
- Let the user select an eligible incident and an existing session in the current project.
- Explain why testing is unavailable when there is no eligible session.
- Build the input form from the registered schema.
- Disable repeat submission while the request is pending.
- Show the structured result and duration on success or a safe error and request ID on failure.
- Clear inputs and results when the tool, project, incident, or session changes.
- Ignore late responses for a previous selection.

### Non-Functional Requirements

- Configure the timeout for each tool call in `application.yml` under
  `incident-copilot.ai.tool-execution.timeout` with `${TOOL_EXECUTION_TIMEOUT:5s}`.
- Reject invalid, zero, or negative durations at startup.
- Limit UTF-8 JSON result data to 32 KiB by default.
- Never retry automatically.
- Bound calculator input length and nesting depth before evaluation.
- Keep arguments, results, and exception details out of execution records and logs.

## Constraints

- Use the authenticated caller and current grants on every request.
- Allow execution only in an active project on an incident in `INVESTIGATING`.
- Catalog access and administrative roles grant no execution override.
- Never call a model, append chat messages, or change incident state during a test.

## Proposed Design

### Execution API

Prefix the route with `/api/v1/projects/{projectId}/incidents/{incidentId}/investigation-sessions/{sessionId}`.
Require the existing authenticated session and CSRF protection.

| Method | Path | JSON request | Success |
| --- | --- | --- | --- |
| POST | `/tool-executions` | `toolName` string and `arguments` object | 200 with `executionId`, `toolName`, `status` (`SUCCEEDED`), `data`, and `durationMs` |

### Authorization

| Scope | Required check |
| --- | --- |
| Investigation | Verify the stored session belongs to the route incident and project. Require `CONTINUE_INVESTIGATION` as the assigned investigator. |
| Tool | Resolve the registered name and enforce availability, `READ_ONLY` risk, and all declared permissions. |
| Incident data | Require `VIEW_INCIDENT` for each target in the same project. Filter search results before counting and paging. |

The route incident identifies the investigation. For details and timeline queries,
`arguments.incidentId` may identify a different incident in that project.
Never accept identity, permissions, or project overrides in the body.

### Shared executor

- Check the investigation scope before resolving the tool.
- Validate arguments against the registered schema before invoking a handler.
- Use the server clock and time zone rules for time operations.
- Parse arithmetic with a restricted grammar. Never evaluate scripts.
- Reuse incident queries and enforce target access before returning any data.
- Cancel outstanding work at the deadline and discard late results.

### Execution records

- Persist a `tool_execution` record before dispatch with an execution ID, request ID,
  actor, project, investigation incident, session, registered tool name, start time, and `RUNNING` status.
- Finish once with `SUCCEEDED`, `FAILED`, or `TIMED_OUT`, duration, and an error code when applicable.
- Record authenticated denials and validation failures as failed attempts using only verified identifiers.
- Return success only after saving the outcome.

## Failure Handling

Return the standard `ApiError` with a safe message and request ID.

| Scenario | Expected Behavior |
| --- | --- |
| Invalid arguments, invalid time zone, or division by zero | 400 `INVALID_ARGUMENTS` |
| Missing session cookie | 401 |
| Invalid CSRF token | 403 `FORBIDDEN` |
| Missing permission, mismatched investigation scope, or prohibited risk level | 403 `ACCESS_DENIED` |
| Unknown tool after authorization | 404 `TOOL_NOT_FOUND` |
| Missing or inaccessible target incident | 404 `INCIDENT_NOT_FOUND` without disclosing existence |
| Investigation no longer active | 409 `INVESTIGATION_NOT_ACTIVE` |
| Registered tool unavailable | 409 `TOOL_UNAVAILABLE` |
| Result exceeds the byte limit | 422 `RESULT_TOO_LARGE` without partial data |
| Deadline exceeded | 504 `EXECUTION_TIMEOUT` |
| Execution storage unavailable | 503. Do not dispatch if the initial record cannot be saved. |
| Unexpected handler failure | 500 `EXECUTION_FAILED` |

## Acceptance Criteria

- [ ] With a fixed clock, `get_current_time` returns the expected offset for the selected zone.
- [ ] `convert_timestamp` converts Unix zero to `1970-01-01T00:00:00Z` in UTC.
- [ ] `calculate` returns 14 for `2 + 3 * 4` and 20 for `(2 + 3) * 4`.
- [ ] An investigator can search by title and use a returned ID to retrieve the matching report and ordered timeline.
- [ ] A cross-project target and a nonexistent target produce indistinguishable errors.
- [ ] An admin or project owner assigned to another investigator's project cannot run tools on that investigator's behalf.
- [ ] Revoking the caller's project access blocks the next submission from an open form.
- [ ] An undeclared `projectId` argument never reaches the handler.
- [ ] A tool classified above read-only never reaches its handler.
- [ ] With no override, a tool still running after five seconds returns `EXECUTION_TIMEOUT`.
- [ ] With `TOOL_EXECUTION_TIMEOUT=10s`, a six-second tool call succeeds.
- [ ] Setting the timeout to `0s`, `-1s`, or an invalid duration prevents startup.
- [ ] A timed-out handler that later completes leaves one timed-out record and no retry.
- [ ] A result one byte over the configured limit exposes no data.
- [ ] A successful manual test leaves the chat history and incident timeline unchanged.
- [ ] A failed test can be located by request ID without storing its arguments or output.
- [ ] Switching sessions during a test prevents the old result from appearing in the new session.

## Open Questions

None

## References

- [Tool Registry](012-tool-registry.md)
- [Investigation Session Management](010-investigation-session-management.md)
