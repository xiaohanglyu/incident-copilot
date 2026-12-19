# 001-002 - Backend Package Structure

**Parent spec** [001 Backend Foundation](001-backend-foundation.md)

## Goal

Organize the backend by business domain and then by responsibility, following
the [Java package conventions](../../../AGENTS.md#java-package-structure).
Other features must be able to reuse pagination and HTTP error handling
without importing access management.

## Requirements

| Package | Responsibility |
|---|---|
| `common.exception` | API exceptions, error bodies, serialization, and global error handling |
| `common.filter` | Request identifiers and their HTTP filter |
| `common.pagination` | Page query validation, offsets, slicing, totals, and response format |
| `access.domain` | Roles, permissions, grants, account state, and resource facts |
| `access.dto` | Request and response records for the access endpoints |
| `access.controller` | HTTP handlers and access-specific request error advice |
| `access.service` | Sign-in provisioning, bootstrap, discovery, and administration |
| `access.repository` | PostgreSQL queries, row mapping, and write locking |
| `access.security`, `access.filter` | Authorization decisions and account session checks |
| `access.config`, `access.exception` | Access settings and domain-specific errors |
| `authentication` | Group OIDC settings, controllers, filters, verification, and provisioning by responsibility |

Move corresponding tests with the code. Keep cross-feature integration
tests and shared test fixtures at the scope they exercise.

## Constraints

- Keep `common` independent of business packages. Keep access-specific
  filters, roles, and validation rules in `access`.
- Preserve the serialized name and fields of `authentication.AuthenticatedUser`
  so existing Redis sessions remain readable.
- Preserve HTTP contracts, Spring security rules, transaction boundaries,
  database migrations, and configuration keys. No new dependencies.

## Acceptance Criteria

- [x] No source or test uses the former `platform.web` package.
- [x] Shared pagination tests cover defaults, boundaries, invalid parameters,
      overflow-safe offsets, empty pages, and totals without access fixtures.
- [x] The access API still rejects malformed requests with `INVALID_REQUEST`.
- [x] A build from fresh class files passes `mvn verify` in `backend/`,
      including the authentication, access, and request ID tests.
