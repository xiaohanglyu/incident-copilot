# 002-002 - Configurable OIDC Provider

**Status** Draft · **Parent spec** [002 Authentication](002-authentication.md)

## Goal

Keep Keycloak for local development and integration tests. Allow a deployment
to use one compatible OIDC provider through configuration alone.

## Requirements

### Provider configuration

Keep the existing issuer, client credentials, and access token audience
settings. Configure the following values per environment. Use the provider's
trusted metadata to populate endpoint URLs at deployment time.

| Setting | Purpose |
|---|---|
| `OIDC_REGISTRATION_ID` | Spring client registration ID, e.g. `keycloak` locally or `enterprise` in production |
| `OIDC_AUTHORIZATION_URI` | Browser authorization endpoint |
| `OIDC_TOKEN_URI` | Backend code exchange |
| `OIDC_JWK_SET_URI` | Signing keys for both ID token and JWT access token verification |
| `OIDC_USER_INFO_URI` | User profile endpoint |
| `OIDC_END_SESSION_URI` | Provider logout endpoint |

- Keep Keycloak URL defaults in local and test configuration. Remove URL
  construction specific to Keycloak from `SecurityConfiguration` and use
  the same configured key source location for both token validators.
- Construct the client registration from explicit settings. Validate
  configuration at startup without contacting the provider. Reject missing
  required settings, malformed URLs, and non-HTTPS production endpoints.
- Document the supported provider profile from 002, including authorization
  code with PKCE, client secret basic authentication, RS256 JWT access
  tokens with the configured audience and matching subject, and OIDC logout.
  Keep all existing token, session, and CSRF checks.

### Routes and identity

- Use the configured registration ID for both
  `/oauth2/authorization/{registrationId}` and
  `/login/oauth2/code/{registrationId}`. Register the exact callback with
  the provider. Preserve the current Keycloak routes locally.
- Make the retry and signed-out pages link to the configured sign-in
  flow. Derive logout redirects from the configured provider.
- Keep `users.id` as the internal UUID and the validated `(issuer, subject)`
  pair as the unique external identity. Registration IDs are routing
  labels only. No schema change or additional external ID is required.
- When replacing an issuer in an existing deployment, invalidate old
  sessions before cutover. A new identity receives a new unprivileged
  account unless an operator has separately verified and migrated the
  mapping. Never link accounts by email or subject alone.

## Constraints

- Preserve the API contracts in 002. Multiple simultaneous providers,
  automatic account linking, and migration tooling are out of scope.
- Do not accept provider endpoints from request parameters or token claims.

## Acceptance Criteria

- [ ] Existing local Keycloak login, profile, CSRF, and logout tests pass.
- [ ] With a test issuer using different endpoint paths and registration ID,
      login, callback, signing key retrieval, profile lookup, retry links,
      and logout work without a code change.
- [ ] Missing required production configuration fails startup. With valid
      configuration and an unreachable provider, the backend starts and
      existing valid sessions for that issuer remain usable.
- [ ] Invalid signatures, issuers, audiences, or subjects prevent sign-in.
- [ ] Repeated sign-ins for one identity return the same local ID. The
      same subject and email under another issuer create a distinct user
      without inheriting the previous user's roles.
