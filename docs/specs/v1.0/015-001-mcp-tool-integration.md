# 015-001 - MCP Tool Integration

## Goal

Let investigators use read-only MCP tools in the agent loop, starting with recent commits and pull requests from hosted GitHub.

## Requirements

- Discover all tool pages on first activation and after a successful template upgrade. Defer discovery for disabled connections until activation.
- Allow manual refresh from the connection details page.
- Show tool names, descriptions, input schemas, and availability by connection.
- Let admins and project owners enable or disable individual eligible tools within their management scope.
- Identify tools by connection and remote name to distinguish identical names across connections.
- Preserve settings for unchanged tools on refresh and withdraw removed tools.
- Keep the last complete catalog if refresh fails and show the failure.
- Include available tools in the project Tool Registry under the existing catalog permissions.
- Route agent requests through Tool Execution and record the connection, tool, and outcome.
- Use the project's connection credentials for MCP calls.
- Support the same stop behavior, timeouts, and call limits as built-in tools.
- Return failures to the agent loop without automatic MCP client retries or changes to the connection's enabled state.
- Record each subsequent agent-requested call separately and count it against the same turn's call limit.

## Constraints

- Require explicit approval of read-only operations before enabling them. A remote annotation alone is insufficient.
- Keep new or changed tool definitions disabled pending review.
- Recheck investigator access, project ownership of the connection, and tool availability before each call.
- Treat remote descriptions and results as untrusted data.
- Exclude secrets from execution records and model input.
- Run automated tests against a mock MCP server without live credentials.

## Acceptance Criteria

- [ ] Two connections exposing the same tool name return results from their respective servers.
- [ ] A failed refresh on the second page leaves the previous catalog intact.
- [ ] A successful refresh removes missing tools and retains enabled states for unchanged tools.
- [ ] A write operation cannot be enabled or invoked.
- [ ] Disabling a connection or tool after discovery prevents the next call from reaching the server.
- [ ] A request referencing another project's connection makes no outbound call.
- [ ] A mock server returning 503 receives one request per agent call and the connection stays enabled.
- [ ] A timed-out call records a failure and the answer does not claim the check succeeded.
- [ ] In a live investigation against a known GitHub repository, the agent retrieves a recent commit and pull request matching the repository history using only the hosted server.
