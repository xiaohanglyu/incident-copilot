# 003-001 - Add Project Members by Email or UUID

Parent spec [003 Access Management](003-access-management.md)

## Goal

Let admins and project owners add an existing active user by exact email
or local user UUID. Keep the global user directory restricted to admins.

## API contract

Add `POST /api/v1/projects/{projectId}/members`. Accept exactly one of
`email` and `userId`, plus a nonempty set of distinct project roles.

```json
{
  "email": "alex@example.com",
  "roles": ["ON_CALL_ENGINEER"]
}
```

```json
{
  "userId": "550e8400-e29b-41d4-a716-446655440000",
  "roles": ["STAKEHOLDER"]
}
```

- Require an authenticated session, valid CSRF token, and
  `MANAGE_PROJECT_MEMBERS` for the target project before resolving the user.
  Only admins can manage disabled projects.
- Trim the email and compare the complete address case-insensitively.
  Count all matching accounts, including disabled ones. For multiple matches,
  require a UUID. Never return candidate identities or support partial search.
- Resolve a single account and apply the [003 safeguards](003-access-management.md#fr-04-protect-accounts-and-ownership).
  Create membership and assign roles atomically. Return 201 with the
  [member representation](003-access-management.md#64-projects-and-membership).
- Preserve the existing UUID-based PUT and DELETE contracts. POST only
  adds new members. Retrying it cannot replace an existing role set.

## Failure handling

Return `ApiError` and leave membership unchanged. Preserve the
[003 error codes](003-access-management.md#7-failure-handling) for invalid
roles, authentication, authorization, self-modification, and disabled users.

- 400 `INVALID_REQUEST` for both or neither identifier, blank or malformed
  values, or an email longer than 320 characters.
- 404 `USER_NOT_FOUND` for no matching account.
- 409 `AMBIGUOUS_EMAIL` for multiple matches.
- 409 `ALREADY_PROJECT_MEMBER` for an existing member.

## Constraints

[Emails can repeat](../../database.md). Store assignments by local UUID.
Do not change the schema, link identities, invite users, or create accounts.
Creating a project still requires initial owner UUIDs.

## Acceptance criteria

- [ ] Admins and owners can add members by UUID or exact email in authorized
      projects. Mixed case and surrounding spaces match. Substrings do not.
- [ ] An owner cannot browse users or resolve accounts through another
      project's endpoint. Unauthorized requests disclose no lookup result.
- [ ] Duplicate emails, including an active and a disabled account, require
      a UUID. Selecting the active UUID adds only that account.
- [ ] Invalid inputs, missing accounts, disabled users, self-assignment,
      invalid roles, and existing membership leave all assignments unchanged.
- [ ] Concurrent additions targeting the same account by email and UUID
      produce one 201 and one 409. The successful role set stays intact.
- [ ] Cover validation with unit tests, persistence and authorization with
      integration tests, and success and failure responses in shared Postman.
