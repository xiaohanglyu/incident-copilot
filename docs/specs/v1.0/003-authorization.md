# 003 - Authorization

**Status** Draft

## 1. Goal

Decide whether the signed-in user may perform an operation on a specific
resource. Let the frontend discover the user's roles and permissions while
the backend enforces every decision.

## 2. Technical Decisions

| Area | Decision |
|---|---|
| Enforcement | Spring Security request rules and Method Security |
| Identity | Local user UUID from the [002 login session](002-authentication.md) |
| Role assignments | PostgreSQL, zero or more roles per user |
| Permission matrix | Defined in code and shared by enforcement and both discovery APIs |
| Default | Deny unless an explicit grant applies |
| Role changes | Effective on the next request after commit, across all instances |

## 3. Functional Requirements

### FR-01 Resolve current roles

- Load assignments by local user ID from PostgreSQL. Reuse the result
  within a request only. Never trust roles from Keycloak, request headers,
  or a previous request's session snapshot.
- A new user has no roles. They can still access the authenticated endpoints
  from 002, including logout, and both discovery endpoints in section 5.
- A user with multiple roles receives the union of their grants. Each
  grant retains its own scope. A role with no grant for an operation
  neither grants it nor cancels a grant from another role.

### FR-02 Define permission scopes

Each grant pairs a permission with a scope. The following scopes implement
the [MVP permission matrix](overview.md#45-permission-matrix).

| Scope | Condition |
|---|---|
| `OWN` | The actor created the incident and is its assigned investigator. |
| `SERVICE` | The actor manages the service that owns the resource. |
| `ALL` | The grant applies platform-wide for this permission only. |
| `AUTHORIZED` | The resource's access policy explicitly permits the actor. |
| `PUBLISHED` | The content is published and explicitly shared with the actor. |

For example, a service owner who is also an on-call engineer can read
evidence for managed services and for their own incidents. Neither grant
lets them approve another investigator's action.

### FR-03 Map roles to permissions

Each cell gives the scope for every permission in that row. A dash means
the role supplies no grant. Stakeholder incident views contain only the
authorized summary and status. Internal history and raw evidence require
separate permissions.

| Permission | `ON_CALL_ENGINEER` | `SERVICE_OWNER` | `ADMIN` | `STAKEHOLDER` |
|---|---|---|---|---|
| `VIEW_INCIDENT`, `VIEW_REPORT` | AUTHORIZED | AUTHORIZED | ALL | AUTHORIZED |
| `CREATE_INCIDENT` | AUTHORIZED | AUTHORIZED | ALL | — |
| `START_INVESTIGATION`, `CONTINUE_INVESTIGATION` | OWN | OWN | OWN | — |
| `VIEW_INVESTIGATION_HISTORY`, `VIEW_RAW_EVIDENCE` | OWN | SERVICE | ALL | — |
| `APPROVE_ACTION`, `GENERATE_POSTMORTEM` | OWN | OWN | OWN | — |
| `MANAGE_INCIDENT_STATUS` | OWN | SERVICE | ALL | — |
| `MANAGE_STAKEHOLDER_ACCESS`, `MANAGE_SERVICE_METADATA` | — | SERVICE | ALL | — |
| `MANAGE_DOCUMENTS`, `MANAGE_SKILLS` | — | SERVICE | ALL | — |
| `REVIEW_POSTMORTEM` | OWN | SERVICE | ALL | PUBLISHED |
| `MANAGE_USERS_AND_ROLES`, `MANAGE_SERVICES` | — | — | ALL | — |
| `MANAGE_TOOL_INTEGRATIONS`, `MANAGE_MODEL_CONFIGURATION` | — | — | ALL | — |
| `VIEW_AUDIT_LOGS`, `MANAGE_FAULT_LAB` | — | — | ALL | — |

For incident creation, evaluate access against the target service. For
approval or rejection, require the assigned investigator on the incident
linked to the action. Even an admin must explicitly approve the exact
action and parameters before execution.

### FR-04 Enforce access

1. Preserve the public and authenticated routes defined in 002. Require
   an explicit access rule for every new business route.
2. At the service boundary, check the requested permission and its scope
   against trusted resource facts. Never accept ownership, service
   membership, or publication status supplied by the caller as proof.
3. Allow the operation only if at least one matching grant applies and
   all mandatory business constraints hold. Deny unknown permissions,
   missing policies, and unresolved scope checks before any side effect.
4. Apply the same rules to list queries before counting or paginating
   results. AI and tool requests operate within the initiating user's scope.

003 provides the decision rules and tests them with representative resource
facts. Each owning feature supplies its database lookups and applies the
rules when it introduces its resources and operations.

## 4. Data Model

Use Flyway migration `V3__create_roles_and_user_roles.sql`. Seed exactly
the four role codes in FR-03. Store no role or permission snapshot in Redis.

| Table | Column | Type | Constraints |
|---|---|---|---|
| `roles` | `code` | `TEXT` | Primary key, restricted to the four predefined codes |
| `user_roles` | `user_id` | `UUID` | Foreign key to `users.id` |
| `user_roles` | `role_code` | `TEXT` | Foreign key to `roles.code` |

The composite primary key `(user_id, role_code)` prevents duplicate
assignments. An empty assignment set grants no business permissions.
Migration leaves existing users unassigned. No user receives admin
privileges automatically.

## 5. API Contract

Both endpoints use the current session cookie, take no parameters or body,
and return HTTP 200 with `application/json` and `Cache-Control: no-store`.
Return an empty array for a user with no roles. Keep `GET /api/v1/me`
unchanged. Examples below show the same stakeholder.

### GET `/api/v1/me/roles`

Return distinct role codes sorted alphabetically.

```json
["STAKEHOLDER"]
```

### GET `/api/v1/me/permissions`

Return distinct `permission` and `scope` pairs sorted by permission, then
scope. Retain multiple scopes for the same permission. Clients may use
these grants to display navigation. Access to a specific record still
requires a backend decision.

```json
[
  {"permission": "REVIEW_POSTMORTEM", "scope": "PUBLISHED"},
  {"permission": "VIEW_INCIDENT", "scope": "AUTHORIZED"},
  {"permission": "VIEW_REPORT", "scope": "AUTHORIZED"}
]
```

### Failure Handling

Use the [001 ApiError contract](001-backend-foundation.md). Include
`X-Request-ID` on every response and match it to the error's `requestId`.

| Scenario | HTTP | Code |
|---|---|---|
| Missing, invalid, or expired session | 401 | `UNAUTHENTICATED` |
| Authenticated user lacks permission or fails the resource check | 403 | `FORBIDDEN` |
| Session store unavailable | 503 | `AUTHENTICATION_UNAVAILABLE` |
| Required role or resource lookup unavailable | 503 | `AUTHORIZATION_UNAVAILABLE` |

Never substitute stale grants or a successful empty response for a failed lookup.

## 6. Out of Scope

- User administration, role assignment APIs, and initial admin provisioning (004).
- Custom roles, editable permission matrices, and role hierarchies.
- Service ownership, incident sharing, and other domain tables and endpoints.

## 7. Acceptance Criteria

- [ ] Migration seeds four roles. PostgreSQL rejects duplicate assignments,
      unknown roles, and nonexistent users.
- [ ] Anonymous requests to both discovery APIs return 401. A signed-in
      user without roles receives two empty arrays and can still sign out.
- [ ] Each role returns the grants in FR-03. Multiple roles preserve
      distinct scopes without duplicate pairs or unrelated privileges.
- [ ] Granting or revoking a role changes both discovery and enforcement
      on the next request using the same session on another instance.
- [ ] A service owner can read evidence inside their service scope and
      cannot read evidence outside it without another applicable grant.
- [ ] A stakeholder alone cannot read raw evidence or unpublished
      postmortems. Publication alone does not grant access.
- [ ] An admin can read another investigator's evidence but cannot approve
      their action. A denied operation returns 403 without changing state.
- [ ] A business route without a policy is denied. Spoofed role or
      ownership fields never change a decision.
- [ ] A role lookup outage returns 503 even after a successful request.
- [ ] `mvn verify` covers the matrix and scope boundaries with unit tests,
      and persistence, session reuse, and protected test routes with
      integration tests. No production test endpoints are introduced.
- [ ] The shared Postman collection checks 401 and 200 responses for both
      endpoints, including role and grant shapes, cache headers, and request IDs.

## References

- [MVP security and privacy](overview.md#133-security-and-privacy)
- [Spring Security Method Security](https://docs.spring.io/spring-security/reference/servlet/authorization/method-security.html)
