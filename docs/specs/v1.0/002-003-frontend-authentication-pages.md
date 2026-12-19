# 002-003 - Frontend Authentication Pages

## Goal

Let users retry a failed or cancelled sign-in and sign in again after logout from public React pages.

## Requirements

| Event | Frontend route | Page content |
|---|---|---|
| Sign-in fails or the user cancels it | `/sign-in-error` | Explain that sign-in did not complete and offer “Try signing in again”. |
| The OIDC provider redirects the user back after logout | `/signed-out` | Confirm sign-out and offer “Sign in again”. |

- Render both routes outside `SessionGate` so anonymous users can open and refresh them.
- Reuse the existing sign-in UI and configured OIDC sign-in link.
- Keep the initial sign-in and expired-session prompts distinct from these pages.
- Keep backend redirects configurable through `AUTH_SIGN_IN_ERROR_URI` and
  `AUTH_POST_LOGOUT_REDIRECT_URI`. Default to the routes above on the public frontend origin.
- Replace the old `.html` destinations in local and full-stack test configuration.
- Register the exact public post-logout URI with the OIDC provider in each environment.
- Serve both routes through the frontend in development and production.
  Remove the old Vite proxy entries for the HTML pages.
- Remove `SignInPagesController` and the backend access rules specific to its two pages.

## Constraints

- Keep OIDC callbacks, session invalidation, cookie handling and CSRF protection on the backend.
- Do not expose provider error details in the redirect URL or the page.
- Do not add API endpoints or dependencies.

## Acceptance Criteria

- [ ] A failed sign-in lands on `/sign-in-error` with a retry link and no provider error details.
- [ ] Cancelling sign-in opens `/sign-in-error` and the user can start a new sign-in.
- [ ] A full-stack browser test completes Keycloak logout and reaches `/signed-out` with the previous session invalidated.
- [ ] Opening or refreshing either route without a session displays the expected React page without starting sign-in.
- [ ] With registration ID `enterprise`, both links open `/oauth2/authorization/enterprise`.
- [ ] Visiting either page directly does not sign the user out.
- [ ] Backend integration tests verify the configured redirect destinations without fetching HTML from Spring.
