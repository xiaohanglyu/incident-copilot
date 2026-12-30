# 039 - MCP OAuth 2.0 Authentication

## Background

An MCP server may require an application identity or consent from a third-party account.
Project investigators need to share that authorization without seeing credentials.

## Goal

Let each project authorize and maintain its own OAuth connections for MCP investigations.

## Non-Goals

- Per-investigator OAuth grants or global client credentials.
- Scheduled token refresh, background reconnection, or automatic tool retries.

## Requirements

### Functional Requirements

| Action | Admin | Project Owner | On-call Engineer | Stakeholder |
| --- | --- | --- | --- | --- |
| Configure template grant type and allowed scopes | Yes | No | No | No |
| Configure clients, authorize, reauthorize, and disconnect | All projects | Own projects | No | No |
| Select scopes within the template allowance | All projects | Own projects | No | No |

- Offer Client Credentials and Authorization Code with PKCE alongside the existing authentication choices.
- In the connection editor, discover authorization metadata from the MCP server first.
- Allow explicit manual endpoint configuration when discovery is unavailable.
- Show the resolved issuer, requested scopes, and authorization status separately from the enabled flag and test result.
- Share the connection grant only with callers who pass existing investigation and tool execution checks.
- Attribute each tool attempt to the actual caller.

### Non-Functional Requirements

- Validate the issuer, intended MCP resource, and approved HTTPS destinations before sending credentials.
- Enforce the pinned template's scope allowance on the backend.
- Encrypt credentials and tokens at rest and exclude them from UI responses, logs, execution records, and model context.
- Serialize concurrent renewal attempts per connection and persist rotated tokens together.

## Constraints

- Keep client credentials and tokens isolated by project and connection.
- Require fresh authorization after changes to the client, resource, issuer, endpoints, or requested scopes.
- Discard pending grants and stored tokens on disconnect. Clear all credentials on connection deletion.
- Reject stale callbacks and renewal results after configuration changes, disconnection, or deletion.

## Proposed Design

### Data model

| Owner | Data |
| --- | --- |
| Template version | Grant type and allowed scopes |
| Connection | Client ID, encrypted client secret when required, discovery mode, issuer, endpoints, selected scopes, authorization status |
| Connection grant | Encrypted access token, expiry when supplied, optional encrypted refresh token, granted scopes and configuration revision |
| Pending browser authorization | Short-lived, single-use state bound to actor, project, connection, revision, issuer, redirect URI, and protected PKCE verifier |

### Authorization flows

```mermaid
sequenceDiagram
    actor Owner as Connection manager
    participant App as Incident Copilot
    participant Auth as Authorization server
    participant MCP as MCP server
    Owner->>App: Authorize project connection
    App->>App: Check scope allowance and destinations
    alt Client Credentials
        App->>Auth: Exchange project credentials
    else Authorization Code with PKCE
        App-->>Owner: Redirect with state and S256 challenge
        Owner->>Auth: Sign in and consent
        Auth-->>Owner: Redirect with code and state
        Owner->>App: Follow callback
        App->>App: Validate state, issuer, revision, and permission
        App->>Auth: Exchange code with PKCE verifier
    end
    Auth-->>App: Token response
    App->>App: Validate grant and store encrypted tokens
    App->>MCP: Test connection with access token
    MCP-->>App: Test outcome
    App-->>Owner: Show authorization and test results separately
```

| Grant | Initial authorization | Renewal before a test or tool call |
| --- | --- | --- |
| Client Credentials | Exchange project client credentials at the token endpoint. | Request a new access token when expired or nearing expiry. |
| Authorization Code with PKCE | Show the callback URL. Open the consent page with an S256 challenge. Validate state, issuer, and current management permission before exchanging the code with its verifier. | Refresh an expiring token when possible. Require consent again if renewal is unavailable. |

### Authorization lifecycle

| Event | Authorization status | Effect |
| --- | --- | --- |
| Created or explicitly disconnected | UNAUTHORIZED | Block tool calls. Offer authorization. |
| Initial authorization or reauthorization succeeds | AUTHORIZED | Require a successful connection test before tool use. |
| Routine renewal succeeds | AUTHORIZED | Continue the pending operation without invalidating the connection test. |
| Grant revoked or renewal permanently rejected | REAUTHORIZATION_REQUIRED | Preserve settings and enabled state. Block calls and offer reauthorization. |

A successful recovery test restores eligibility for previously enabled connections. A disabled connection remains disabled.

## Failure Handling

| Scenario | Expected Behavior |
| --- | --- |
| Metadata contains an unsafe endpoint or inconsistent issuer | Stop before sending credentials. Apply the same validation to manual settings. |
| Requested or granted scopes exceed the allowance | Reject authorization and do not use the token. |
| User denies consent or callback validation fails | Leave the connection without a new grant. |
| Token service temporarily unavailable | Fail the pending operation without clearing the grant or requiring new consent. |
| MCP server rejects an access token as invalid | Require reauthorization and do not replay the tool call. |

## Acceptance Criteria

- [ ] Two projects using the same template obtain tokens with independent client credentials.
- [ ] An owner cannot initiate or complete authorization for another project.
- [ ] Discovery populates endpoints without manual entry for a server with valid metadata.
- [ ] An owner can authorize using validated manual endpoints when discovery is unavailable.
- [ ] A direct request for a disallowed scope fails before contacting the authorization server.
- [ ] Replaying a successful PKCE callback cannot replace the stored grant.
- [ ] An authorized investigator can use the shared grant without an individual OAuth login.
- [ ] Concurrent calls with an expiring token share one successful renewal.
- [ ] A rejected refresh grant blocks tool dispatch while preserving the enabled flag.
- [ ] Reauthorization alone cannot resume tool calls before a successful test.
- [ ] Disconnecting during renewal prevents the late response from restoring access.

## Open Questions

None

## References

- [MCP Authorization](https://modelcontextprotocol.io/specification/latest/basic/authorization)
- [MCP OAuth Client Credentials extension](https://modelcontextprotocol.io/extensions/auth/oauth-client-credentials)
