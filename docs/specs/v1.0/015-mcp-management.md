# 015 - MCP Management

## Background

Projects need separate credentials and endpoints even when they use the same MCP service.
A template change must leave existing connections usable.

## Goal

Let project owners configure, test, and upgrade independent MCP connections using versioned global templates.

## Non-Goals

- Deploying MCP servers or executing investigation tools.
- OAuth 2.0 authorization flows.
- Custom form schemas, automatic upgrades, rollback, and restoration of deleted templates.

## Requirements

### Functional Requirements

| Action | Admin | Project Owner | On-call Engineer | Stakeholder |
| --- | --- | --- | --- | --- |
| Manage global templates and inspect history | Yes | No | No | No |
| Select enabled templates | Yes | Yes | No | No |
| Manage, test, and upgrade connections | All projects | Own projects | No | No |

- In Admin → MCP Templates, list, view, create, edit, enable, disable, and soft-delete templates.
- Seed GitHub once with the hosted read-only endpoint and bearer authentication. Apply the same management rules to all templates.
- In Project → MCP Servers, list, view, create, edit, test, enable, disable, upgrade, and soft-delete connections.
- Show each connection's name, template, pinned version, available upgrade, enabled state, and last test result.
- Allow multiple independent connections to the same template in one project.
- Let the project supply the server URL, initially populated from the optional template default.
- Let projects add, edit, or remove header key-value pairs and mark sensitive values as secret.

### Non-Functional Requirements

- Enforce project scope and permissions on the backend.
- Validate destinations before outbound requests and prevent redirects from forwarding credentials to other destinations.
- Encrypt stored secrets and exclude them from responses, logs, and model context.
- Never forward stored secrets to a changed destination without fresh credentials.

## Constraints

- Support Streamable HTTP only.
- Require a valid server URL and configuration before saving. Reachability is checked separately.
- Reject duplicate header names case-insensitively and conflicts with authentication or protocol headers.
- Reject template defaults for secret headers.

## Proposed Design

### Data model

```mermaid
erDiagram
    mcp_template ||--|{ mcp_template_version : records
    mcp_template_version ||--o{ mcp_connection : configures
    project ||--o{ mcp_connection : owns
```

| Entity | Stored information |
| --- | --- |
| mcp_template | ID, name, enabled flag, creation and update times, deletion time |
| mcp_template_version | Template ID, version number, description, transport, optional default URL, authentication type, header defaults and secret flags, author and creation time |
| mcp_connection | Project ID, template version ID, name, description, resolved URL, headers, encrypted credentials, configuration revision, enabled flag, test revision, result, time and sanitized failure reason, deletion time |

### Authentication

| Template choice | Project configuration |
| --- | --- |
| None | No credentials |
| Bearer token | Token |
| API key | Header name and secret value |
| Basic | Username and password |

### Template lifecycle

| Action | Effect |
| --- | --- |
| Create | Start at version 1. |
| Save an edit | Append an immutable version. Preserve the template's enabled state. |
| Enable | Offer only the latest version for creation and upgrades. |
| Disable | Hide the template from creation and upgrade choices. |
| Soft-delete | Record deletion even if referenced. Retain history for pinned connections. |

Existing connections remain pinned and usable through all template changes.

### Connection lifecycle

| Action | Effect |
| --- | --- |
| Save without testing | Create a disabled connection with no successful test. |
| Test Connection | Initialize an MCP session and request the tool list. Associate the result with the exact settings tested. |
| Enable | Require the latest test of the current configuration to have succeeded. |
| Disable | Stop new tool calls and retain settings. |
| Save a name or description change | Preserve test validity and enabled state. |
| Save changed URL, credentials, authentication, or headers | Invalidate the previous test. Keep the connection disabled until the new settings pass testing and the user enables it. |
| Soft-delete | Disable the connection, record deletion, soft-delete its tools, clear credentials and secret headers, and remove it from active lists. Preserve historical execution records. |

### Test Connection retries

- Apply the same backend retry settings to manual tests and upgrade tests.
- By default, allow two retries after the initial attempt. Wait one second before the first retry and two seconds before the second.
- Limit the entire test to ten seconds by default, including requests and waits. Stop when the deadline expires.
- Retry only transient network failures, connection timeouts, and HTTP 429, 502, 503, or 504 responses.
- For HTTP 429, wait at least the valid `Retry-After` interval. Stop if the wait would consume the remaining budget.
- Publish one final result per test. Show `UNTESTED` for untested settings, `SUCCESS` on success, or `FAILED` with a sanitized reason on final failure.
- A failed retest of unchanged settings leaves an active connection enabled and eligible for tool calls.

### Manual upgrade

```mermaid
sequenceDiagram
    actor Owner as Connection manager
    participant App as Incident Copilot
    participant Server as MCP server
    Owner->>App: Review latest version and supply missing settings
    App->>Server: Test proposed settings
    Server-->>App: Initialization and tool list result
    App->>App: Recheck revision and target eligibility
    alt Test passed and target still eligible
        App->>App: Commit settings and version together
        App-->>Owner: Show upgraded connection
        opt Connection enabled
            App->>Server: Rediscover tools
        end
    else Test failed or settings became stale
        App-->>Owner: Show failure and keep original connection
    end
```

- Offer the latest version of the same enabled, undeleted template.
- Prefill the current URL and compatible project settings.
- Apply defaults for newly introduced headers and request any missing secrets.
- Require fresh credentials when the authentication method changes.
- Test the proposed settings before replacing the pinned version and configuration together.
- Preserve the prior enabled state on success and request tool rediscovery.

## Failure Handling

| Scenario | Expected Behavior |
| --- | --- |
| Invalid credentials, timeout, or protocol failure | Report the failure category without disclosing secrets. |
| Settings change during a test | Discard the stale result. |
| Proposed upgrade fails testing | Keep the old version, credentials, enabled state, and test result. |
| Target version becomes ineligible during upgrade | Reject the upgrade and reload the available version. |
| Deleted connection requested for use | Reject before contacting the server. |

## Acceptance Criteria

- [ ] An admin edits the seeded GitHub template and sees the original version as read-only.
- [ ] New connections can select only the latest enabled version.
- [ ] A project owner cannot edit templates or manage another project's connections.
- [ ] On-call engineers and stakeholders cannot test or modify connections through the API.
- [ ] A project owner can save an unreachable endpoint but cannot enable it.
- [ ] A successful connection test against hosted GitHub permits activation without a local MCP server.
- [ ] Renaming an enabled connection leaves it usable without another test.
- [ ] Changing a URL, credential, or header blocks activation until the revised settings pass.
- [ ] A delayed successful test for an older revision cannot authorize activation.
- [ ] A failed upgrade leaves the original connection usable.
- [ ] A successful upgrade retains the project URL and applies new header defaults.
- [ ] Soft-deleting a referenced template leaves its existing connections usable.
- [ ] Soft-deleting one connection clears its secrets, retains its execution history, and leaves a second connection unaffected.
- [ ] A mock server returning 503 twice and then succeeding produces one successful test after three attempts.
- [ ] A 429 with a 30-second retry delay ends the test without another request under the default deadline.
- [ ] A 401 or MCP protocol error ends the test on the first attempt.
- [ ] A failed retest shows the failure reason while the unchanged active connection remains usable.

## Open Questions

None

## References

- [GitHub MCP server configuration](https://github.com/github/github-mcp-server/blob/main/docs/server-configuration.md)
