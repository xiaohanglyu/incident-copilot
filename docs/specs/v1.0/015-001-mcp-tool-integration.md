# 015-001 - MCP Tool Integration

## Background

A remote server can change its tool list independently of local approvals and deletions.

## Goal

Let investigators use read-only MCP tools in the agent loop, starting with recent commits and pull requests from hosted GitHub.

## Non-Goals

- Remote tool administration and write operations.

## Requirements

### Functional Requirements

- Discover all tool pages on first activation and after a successful template upgrade. Defer discovery for disabled connections until activation.
- Allow manual refresh from the connection details page.
- Show tool names, descriptions, input schemas, and availability by connection.
- Let admins and project owners enable, disable, soft-delete, or manually re-add individual eligible tools within their management scope.
- Identify tools by connection and remote name to distinguish identical names across connections.
- Track remote availability independently of enabled and deleted state. Preserve settings for unchanged tools on refresh.
- Mark missing tools unavailable only after a complete refresh. Revalidate definitions when tools reappear.
- Soft-delete only the local registration. Hide it from the active catalog and retain past executions.
- Keep deleted tools excluded across refreshes. Offer explicit re-add in Discover Tools while the remote definition exists. Re-add as disabled pending review.
- Include available tools in the project Tool Registry under the existing catalog permissions.
- Route agent requests through Tool Execution and record the connection, tool, and outcome.
- Use the project's connection credentials for MCP calls.

### Non-Functional Requirements

- Support the same stop behavior, timeouts, and call limits as built-in tools.
- Return failures to the agent loop without automatic MCP client retries or changes to the connection's enabled state.
- Record each subsequent agent-requested call separately and count it against the same turn's call limit.

## Constraints

- Require explicit approval of read-only operations before enabling them. A remote annotation alone is insufficient.
- Keep new or changed tool definitions disabled pending review.
- Recheck investigator access, project ownership of the connection, and an available, enabled, undeleted tool before each call.
- Treat remote descriptions and results as untrusted data.
- Exclude secrets from execution records and model input.
- Run automated tests against a mock MCP server without live credentials.

## Proposed Design

```mermaid
flowchart TD
    A[Fetch discovery pages] --> B{All pages received?}
    B -->|No| C[Keep last complete catalog]
    B -->|Yes| D{Compare by connection and remote name}
    D -->|Missing remotely| E[Mark unavailable]
    D -->|Present but deleted locally| F[Offer manual re-add only]
    D -->|New or changed| G[Disable pending review]
    D -->|Unchanged| H[Mark available and retain local settings]
    F -->|Manager re-adds| G
```

## Failure Handling

| Scenario | Expected Behavior |
| --- | --- |
| Refresh fails | Keep the last complete catalog and show the failure. |

## Acceptance Criteria

- [ ] Two connections exposing the same tool name return results from their respective servers.
- [ ] A failed refresh on the second page leaves the previous catalog intact.
- [ ] A successful refresh marks missing tools unavailable and retains enabled states for unchanged tools.
- [ ] A deleted tool stays hidden across refreshes until a manager re-adds it in Discover Tools.
- [ ] A re-added tool cannot run before explicit review and activation.
- [ ] Deleting a connection soft-deletes its registrations without deleting remote tools or past executions.
- [ ] A write operation cannot be enabled or invoked.
- [ ] Disabling a connection or tool after discovery prevents the next call from reaching the server.
- [ ] A request referencing another project's connection makes no outbound call.
- [ ] A mock server returning 503 receives one request per agent call and the connection stays enabled.
- [ ] A timed-out call records a failure and the answer does not claim the check succeeded.
- [ ] In a live investigation against a known GitHub repository, the agent retrieves a recent commit and pull request matching the repository history using only the hosted server.

## Open Questions

None

## References

- [MCP Management](015-mcp-management.md)
- [Tool Execution](013-tool-execution.md)
