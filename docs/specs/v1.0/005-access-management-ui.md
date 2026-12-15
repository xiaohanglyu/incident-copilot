# 005 - Access Management UI

## Goal

Connect the [004 shell](004-frontend-foundation.md) to
[002 authentication](002-authentication.md) and
[003 access management](003-access-management.md). Users can sign in,
choose a project, and manage the resources they are authorized to change.

## Requirements

### Session and navigation

- Start the backend OIDC flow and return to the app after sign-in. Refresh
  CSRF and restore the session on reload. Show the display name, falling
  back to email and then local UUID. Make the user's own UUID easy to copy.
- Load `/api/v1/me` and every page of `/api/v1/me/roles` and
  `/api/v1/me/permissions`. Hide protected actions until access is known.
  Offer retry on failure. Users without grants can see a no-access message
  and sign out.
- List accessible active projects. On selection, update navigation and data
  using global grants and grants for that project only. Keep administrative
  controls separate. Ignore late responses from the previous project.
- Use the protected logout form from 002. On logout or expiry, cancel pending
  requests, clear user caches and CSRF state, and ignore stale responses.
  Distinguish first-time sign-in from an expired session. For a permission
  denial, hide the affected content and preserve the session.

### Administration

- Admins can filter, sort, and page through users, inspect details, change
  global roles, and enable or disable accounts.
- Admins can list, create, edit, disable, and reactivate projects. Select
  at least one active initial owner from the admin directory by UUID or
  email and submit the selected UUIDs.
- Owners can edit the name and description of their active projects.
  Only admins can inspect and maintain disabled projects.

### Project members

- Admins and authorized owners can page through members, edit project
  roles, appoint owners, and remove members. Prevent self-modification.
- Provide one **Email or user UUID** field and a project role selector.
  Submit the identifier and roles through [003-001](003-001-add-project-members.md).
  Do not query the global directory from the owner form.
- If the email matches several accounts, keep the selected roles and ask
  for the user's UUID. If already a member, offer role editing separately.
  Explain missing or disabled accounts and last-admin or last-owner conflicts.
- Refresh affected lists after successful changes. Keep role edits and
  removal on the existing UUID-based endpoints.

## Acceptance criteria

- [ ] Playwright verifies local Keycloak sign-in, refresh, sign-out,
      no-access accounts, and expiry with a request in flight.
- [ ] Switching from owner in one project to stakeholder in another removes
      management controls and prior project data. Direct access is denied.
- [ ] Admins can manage users and projects. Owners cannot open admin screens.
      No action can remove the last active admin or an active project's last
      active owner.
- [ ] On phone and desktop, add a member by email, resolve an ambiguous
      email with a UUID, edit roles, and remove a member. A duplicate add
      preserves the original roles.
- [ ] Vitest covers paginated grants, failed lookups, permission denials,
      stale responses, and form errors. Use the [004 viewports](004-frontend-foundation.md#responsive-behavior)
      for browser tests.
