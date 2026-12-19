# 005-001 - Full-stack Integration Tests for Access Management

Parent spec [005 Access Management UI](005-access-management-ui.md)

## Goal

Verify that changes made through the UI persist and affect what another
signed-in user can see and do. Run these checks automatically on pull
requests and pushes to main.

## Existing coverage

The [live session tests](../../../frontend/e2e-live/session.spec.ts) cover
Keycloak sign-in, reload, sign-out, an account without grants, and session
expiry with a pending request. Keep these checks. The [controlled browser
tests](../../../frontend/e2e/) cover project and member interactions with
simulated responses. Extend the live suite to verify the same boundaries
against real services.

## Requirements

### Environment and accounts

- Reuse [the live Playwright configuration](../../../frontend/playwright.live.config.ts)
  and follow the [testing guide](../../testing.md). Keep the existing
  `npm run test:live` entry point in `frontend/`.
- Provision isolated PostgreSQL, Redis, and Keycloak instances. Start Spring
  Boot with the local profile and use Vite on port 5173 for the OIDC round
  trip. Wait for the imported realm, backend health, and frontend readiness.
- Bootstrap Alice as the global admin. Sign Bob, Carol, and Dave in before
  assigning memberships so their local profiles exist. Bob and Dave start
  without global roles. Carol starts without grants and must have none after
  each scenario. Dave only owns projects that Bob must not manage, because an
  admin cannot be a project owner.
- Use separate browser contexts and unique project names. Each scenario
  creates its own prerequisites and can run alone. Restore temporary grants
  even on failure. Keep one worker while tests share accounts.

### Project lifecycle and authorization

1. Alice creates a project through the UI with Bob as its initial owner.
   Bob reloads his project list, opens the project, and edits its description.
   Alice reloads and sees the change.
2. Alice creates a second project owned by Dave and gives Bob only the
   stakeholder role in it.
   Switching to it clears the first project's data and management controls.
   Direct navigation to restricted screens reveals no protected data.
   Bob's authenticated requests to list the second project's members and
   the global user directory return 403. His own profile remains accessible.
3. Alice disables a project owned by Bob. After reload Bob cannot open it
   or list its members. Alice reactivates it and Bob regains owner access
   without a new membership assignment.

### Membership and safeguards

- Bob adds Carol by email as a stakeholder. After reload Carol can open the
  project. A duplicate add with a different role returns 409
  `ALREADY_PROJECT_MEMBER` and leaves the original role intact.
- Bob edits Carol's role, verifies it after reload, then removes her.
  Carol reloads and loses project access. Verify the membership changes
  against [003-001](003-001-add-project-members.md).
- Alice attempts to remove Bob as the only active owner of an active
  project. Verify the conflict and confirm after reload that Bob remains
  owner. Use a different actor from the target so the test exercises the
  ownership rule independently of self-modification.

### CI execution

Add a separate live job to [CI](../../../.github/workflows/ci.yml). Use
temporary credentials shared by the test services and runner. Fail on
missing configuration, readiness timeout, skipped required scenarios, or
failed assertions. Report the failing scenario and viewport without exposing
credentials or session data. Release only resources created for the run,
including when setup or a test fails.

## Acceptance criteria

- [ ] The existing session checks and new project and membership scenarios
      pass on the [004 viewports](004-frontend-foundation.md#responsive-behavior)
      with real backend responses.
- [ ] A second user's browser observes persisted edits, revoked access,
      and restored access after reload. Forbidden requests leave the
      authenticated session usable.
- [ ] Duplicate membership and last-owner conflicts preserve stored roles.
- [ ] A second run passes without manual data cleanup. Running the no-access
      scenario after membership tests still finds Carol without grants.
- [ ] Pull requests and pushes to main run the live job independently of
      the controlled browser suite. Missing credentials cannot yield a
      passing job with skipped tests.
