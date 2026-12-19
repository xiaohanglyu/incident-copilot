# 003 - Access Management

## 1. Goal

Manage users, projects, membership, and authorization in one feature.
A project groups people, knowledge, and incidents. A service is one possible
affected component. For example, a checkout outage belongs to the Commerce
project even before engineers know whether the cause is a service, a
database, or a shared network.

Each incident belongs to exactly one project and can affect zero or more
services. Adding an affected service never grants access to the incident.

## 2. Technical Decisions

| Area | Decision |
|---|---|
| Identity | Local user UUID from [002 Authentication](002-authentication.md) |
| Authorization | Spring Security request rules and Method Security, deny by default |
| Storage | PostgreSQL for accounts, projects, and assignments. Redis for login sessions |
| Permissions | One code-defined matrix for discovery and enforcement |
| Package | Keep local user management in `access` and OIDC in `authentication`. Follow the [Java package conventions](../../../AGENTS.md#java-package-structure) for subpackages. |
| Pagination | Offset, zero-based pages, default size 10, maximum 100 |

## 3. Roles and Permissions

### 3.1 Role assignments

| Role | Assignment | Responsibility |
|---|---|---|
| `ADMIN` | Global | Manage accounts, global roles, projects, and platform settings |
| `PROJECT_OWNER` | Project | Manage project metadata, members, operational knowledge, and incidents |
| `ON_CALL_ENGINEER` | Project | Create incidents and investigate those they initiate |
| `STAKEHOLDER` | Project | Read explicitly shared incidents and authorized published content |

JIT creates users without roles. FR-01 handles the first admin separately. A user can hold multiple roles within one project
and different roles in other projects. Combine grants only within the
requested project plus applicable global grants. For example, an owner of
Commerce who is a stakeholder in Billing cannot manage Billing members.

### 3.2 Permission matrix

Each cell specifies the scope of the permission in that row. A dash grants
nothing. **All** spans projects, **Project** requires the assignment in that
project, **Own** additionally requires the assigned investigator, **Shared**
requires explicit incident access, and **Published** also requires publication.
All grants remain subject to section 4. Admins do not need project membership.

| Permission | Admin | Project owner | On-call engineer | Stakeholder |
|---|---|---|---|---|
| `MANAGE_USERS_AND_ROLES`, `MANAGE_PROJECTS` | All | — | — | — |
| `VIEW_PROJECT` | All | Project | Project | Project |
| `MANAGE_PROJECT_METADATA`, `MANAGE_PROJECT_MEMBERS` | All | Project | — | — |
| `MANAGE_DOCUMENTS`, `MANAGE_SKILLS` | All | Project | — | — |
| `VIEW_INCIDENT`, `VIEW_REPORT` | All | Project | Project | Shared |
| `CREATE_INCIDENT` | All | Project | Project | — |
| `START_INVESTIGATION`, `CONTINUE_INVESTIGATION` | Own | Own | Own | — |
| `VIEW_INVESTIGATION_HISTORY`, `VIEW_RAW_EVIDENCE` | All | Project | Own | — |
| `APPROVE_ACTION`, `GENERATE_POSTMORTEM` | Own | Own | Own | — |
| `MANAGE_INCIDENT_STATUS` | All | Project | Own | — |
| `MANAGE_STAKEHOLDER_ACCESS` | All | Project | — | — |
| `REVIEW_POSTMORTEM` | All | Project | Own | Published |
| `MANAGE_TOOL_INTEGRATIONS`, `MANAGE_MODEL_CONFIGURATION` | All | — | — | — |
| `VIEW_AUDIT_LOGS`, `MANAGE_FAULT_LAB` | All | — | — | — |

Stakeholder access exposes only shared summaries, published updates,
explicitly authorized reports, and shared published postmortems. A shared
incident never grants access to internal conversations or raw evidence.
Only the assigned investigator may approve or reject an action, including
when the actor is an admin. Approval covers the exact operation and parameters.

## 4. Functional Requirements

### FR-01 Bootstrap the first admin

- Optionally configure `BOOTSTRAP_ADMIN_SUBJECT`. Match both the validated
  issuer against `OIDC_ISSUER_URI` and the subject against this exact value.
  Empty configuration, email matches, and first arrival grant nothing.
- On a matching active user's sign-in, grant `ADMIN` and record
  `BOOTSTRAP_ADMIN` in one transaction. Serialize concurrent attempts.
  If an active admin already exists, mark initialization complete without
  granting another user admin rights.
- Once initialized, removing or changing the setting, restarting the backend,
  or signing in again cannot repeat the grant. Never bootstrap a disabled user.

### FR-02 Manage accounts

- Admins can list and inspect local users, replace global roles, and enable
  or disable accounts. Preserve OIDC-managed names, emails, and identities.
- Keep JIT provisioning from 002. New accounts are `ACTIVE`. A disabled
  account cannot sign in or regain access through profile synchronization.
- Disabling an account invalidates all its sessions across instances. Reject
  old sessions even after reactivation. Require a fresh sign-in. Keep roles,
  incident ownership, and historical records intact.

### FR-03 Manage projects and members

- Admins create projects, change project status, and manage membership.
  Create an active project and its initial active owners atomically.
- All owners are peers. Within their project, owners can edit metadata,
  inspect members and their project roles, add or remove members, and
  appoint other owners. They cannot grant global roles or browse all users.
- Add an existing active user by local UUID. Membership begins with the
  first project role and ends when the member is removed. Removing one
  project membership leaves all other assignments intact.
- A disabled project retains its members and history. Only admins can
  inspect or maintain it. Block operational activity until reactivation.
  Require at least one active owner before reactivation.

### FR-04 Protect accounts and ownership

- No user, including an admin, may change their own status, global roles,
  or project roles. This includes adding or removing themselves and naming
  themselves as an initial owner. Bootstrap is a system operation.
- After bootstrap, preserve at least one active admin. Every active project
  must have at least one active owner. Count distinct active users.
- Check all affected projects before disabling a user. Reject the entire
  change if any project would lose its last active owner.
- Serialize conflicting changes and recheck actor privileges and invariants
  inside the write transaction. Concurrent requests cannot bypass these rules.

### FR-05 Enforce access

- Preserve 002 public routes, profile, CSRF, and logout. Active users without
  roles may inspect their own empty grants and list their visible projects.
- Resolve current status and grants from PostgreSQL on each request. Changes
  take effect on the next request after commit on every instance. Never
  authorize from provider roles, client claims, or stale session grants.
- Derive the owning project from stored resource relationships. Reject
  mismatched parent IDs. Filter before counting and paginating. Apply
  identical checks to backend operations initiated by AI or tools.
- Deny unconfigured operations and unresolved scopes before side effects.
  Feature 003 supplies the policy and tests it with representative facts.
  Later features supply incident, publication, and resource lookups.

## 5. Data Model

Add new Flyway migrations after V2. Keep existing user UUIDs and the
unique `(issuer, subject)` external identity. Do not edit applied migrations.

| Table | Fields and constraints |
|---|---|
| `users` (extend) | `status` TEXT default ACTIVE, `disabled_at` TIMESTAMPTZ and `disabled_by` UUID referencing users, both nullable, `session_version` BIGINT default 0 |
| `roles` | `code` TEXT primary key, `scope` TEXT (GLOBAL or PROJECT). Seed only the four pairs in section 3.1 |
| `user_roles` | `user_id` UUID, `role_code` TEXT. Composite primary key. Global roles only |
| `projects` | `id` UUID primary key, `name` VARCHAR(100) unique and nonblank, nullable `description` TEXT, `status` TEXT, `created_by` UUID, `created_at` and `updated_at` TIMESTAMPTZ |
| `project_user_roles` | `project_id` UUID, `user_id` UUID, `role_code` TEXT. Composite primary key. Project roles only |
| `system_initializations` | `name` TEXT primary key, `completed_at` TIMESTAMPTZ |

Fields are required unless marked nullable. Enforce foreign keys for user,
project, and role references. Restrict both status fields to `ACTIVE` and
`DISABLED`. Record the disabling actor and time together and clear both
on reactivation. Existing users start active without automatic role grants.

Store the current session version at sign-in. Increment it on disable in
the account transaction. Reject and invalidate missing or mismatched
versions on protected requests so an old Redis session cannot regain
access. Sessions issued before this migration require a fresh sign-in.

## 6. API Contract

Prefix all routes below with `/api/v1`. Use the 002 session cookie and CSRF
protection on writes. Responses carry `X-Request-ID` and
`Cache-Control: no-store`. Use JSON, camelCase, UUID strings, and UTC timestamps.
Keep `GET /api/v1/me` unchanged.

### 6.1 Lists

Use `page=0&size=10` by default. Require page ≥ 0 and size 1–100.
All filters are optional and combined with AND. An out-of-range page
returns empty content with the filtered totals. Sort before slicing and
use ID as the final tie-breaker for users, projects, and members.

Example response for `GET /api/v1/me/roles`:

```json
{
  "content": [
    {"role": "PROJECT_OWNER", "projectId": "2b9179e5-0799-4300-983c-5472ce4e60b2"}
  ],
  "page": 0,
  "size": 10,
  "totalElements": 1,
  "totalPages": 1
}
```

### 6.2 Current user and role catalog

| Method and path | Access | 200 response content |
|---|---|---|
| GET `/me/roles` | Active user | Distinct `role`, `projectId` pairs |
| GET `/me/permissions` | Active user | Distinct `permission`, `scope`, `projectId` triples |
| GET `/roles` | Admin | Role definitions with `code` and `scope`, sorted by code |

For discovery, use null `projectId` for grants derived from global roles.
Return project-specific grants only for active projects. Sort by project ID
(null first), then role or permission and scope. Scope values are `ALL`,
`PROJECT`, `OWN`, `SHARED`, or `PUBLISHED`. Discovery never substitutes for
an access decision on a particular resource.

### 6.3 Users (admin only)

| Method and path | Request | Success |
|---|---|---|
| GET `/users` | Filters below | 200 user page |
| GET `/users/{userId}` | None | 200 user detail |
| PUT `/users/{userId}/roles` | `{"roles":["ADMIN"]}` | 204 |
| PATCH `/users/{userId}/status` | `{"status":"DISABLED"}` | 204 |

- Exact filters: `id`, `displayName`, `email`, `role`, `status`. Ignore case
  for name and email. Match a role in any assignment without duplicating
  users. Sort by `createdAt,desc` by default. Allow ascending or descending
  order on `createdAt`, `displayName`, or `lastLoginAt`.
- Return `id`, `displayName`, `email`, `status`, `globalRoles`, `lastLoginAt`,
  and `createdAt`. Detail adds `updatedAt`, `disabledAt`, and `disabledBy`.
  Preserve nullable profile fields. Never expose provider credentials.
- PUT replaces global roles only. An empty array clears them.

### 6.4 Projects and membership

| Method and path | Access and input | Success |
|---|---|---|
| POST `/projects` | Admin, body below | 201 project and Location header |
| GET `/projects` | Admin sees all, others see their active projects | 200 project page |
| GET `/projects/{projectId}` | Admin or project member | 200 project |
| PATCH `/projects/{projectId}` | Admin or owner, name and/or description | 200 updated project |
| PATCH `/projects/{projectId}/status` | Admin, `{"status":"ACTIVE"}` | 204 |
| GET `/projects/{projectId}/members` | Admin or owner | 200 member page |
| PUT `/projects/{projectId}/members/{userId}/roles` | Admin or owner, `{"roles":["PROJECT_OWNER"]}` | 204 |
| DELETE `/projects/{projectId}/members/{userId}` | Admin or owner | 204 |

```json
{
  "name": "Commerce",
  "description": "Checkout, payments, and shared infrastructure",
  "ownerIds": ["550e8400-e29b-41d4-a716-446655440000"]
}
```

- Creation requires a name and at least one distinct active owner. Description
  is optional. Return `id`, `name`, `description`, `status`, `createdBy`,
  `createdAt`, and `updatedAt`. Sort project pages by creation time descending.
- Member pages return `userId`, `displayName`, `email`, `status`, and sorted
  `roles` for this project only. Sort members by user ID.
- PUT creates or replaces the target's project role set. Require a nonempty
  array of distinct project roles. DELETE removes all roles in this project.
  Repeating a successful replacement produces no duplicate assignments.

## 7. Failure Handling

Use [001 ApiError](001-backend-foundation.md) with a matching request ID.
Authenticate and authorize before returning target details. For authorized
actors, check self-modification before last-admin or last-owner rules.

| HTTP | Code | Condition |
|---|---|---|
| 400 | `INVALID_REQUEST`, `INVALID_ROLE`, `INVALID_ROLE_SCOPE` | Invalid payload, pagination, filter, role, or assignment scope |
| 401 | `UNAUTHENTICATED` | Missing, expired, or invalidated session |
| 403 | `FORBIDDEN` | Missing permission, wrong project, or invalid CSRF token |
| 403 | `USER_DISABLED` | A disabled account is detected during an authenticated request. Subsequent invalidated sessions return 401 |
| 404 | `USER_NOT_FOUND`, `PROJECT_NOT_FOUND` | Authorized lookup of an unknown user or project |
| 409 | `SELF_MODIFICATION_NOT_ALLOWED` | Attempt to change one's own roles or status |
| 409 | `LAST_ACTIVE_ADMIN`, `LAST_ACTIVE_PROJECT_OWNER` | Change would violate an active administrator or owner requirement |
| 409 | `PROJECT_NAME_ALREADY_EXISTS` | Duplicate project name |
| 409 | `USER_DISABLED` | Attempt to add a disabled account to a project |
| 503 | `AUTHENTICATION_UNAVAILABLE`, `AUTHORIZATION_UNAVAILABLE` | Required session or permission store unavailable |

## 8. Out of Scope

- Manual account creation, password management, identity linking, and
  physical deletion of users or projects.
- Custom roles, editable permissions, and multiple tenants.
- Service inventory, infrastructure modeling, and implementation of
  incident, document, or investigation features.

## 9. Acceptance Criteria

- [ ] Concurrent matching sign-ins bootstrap exactly one admin. An unset
      subject or nonmatching identity grants nothing. Revocation survives login.
- [ ] Database migrations preserve users and prevent duplicate assignments,
      unknown references, and invalid role scopes.
- [ ] Users without roles can read their profile and empty discovery pages.
      Membership and permission discovery preserve project boundaries.
- [ ] Admin searches match exact IDs, names, and emails. Combined filters,
      duplicate role matches, empty pages, and sizes 0, 1, 10, 100, and 101
      produce the documented results.
- [ ] A disabled user cannot sign in or use any prior session, including on
      another instance or after reactivation. Fresh login restores access.
- [ ] Creating a project without a valid owner leaves no project row.
      Multiple owners can manage peers in that project only.
- [ ] No user can change their own roles or status through any write path.
      Concurrent changes cannot leave the system without an active admin
      after bootstrap or an active project without an active owner.
- [ ] A user who owns A and is a stakeholder in B cannot manage B or view
      its raw evidence. Sharing and publication checks still apply in B.
- [ ] A project-wide incident with no identified service can be authorized.
      Admins cannot approve an action on another investigator's incident.
- [ ] Role changes apply on the next request across instances. Missing
      policies and unavailable stores never grant access.
- [ ] `mvn verify` includes unit tests for grants and integration tests for
      PostgreSQL constraints, concurrency, Redis sessions, and API errors.
- [ ] The shared Postman collection covers success, pagination, 401, 403,
      and 409 responses with assertions for status, headers, and body.

## References

- [MVP overview](overview.md) and [Glossary](../../glossary.md)
- [Configurable OIDC provider](002-002-configurable-oidc-provider.md)
