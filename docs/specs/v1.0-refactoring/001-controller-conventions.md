# 001 - Controller Conventions

## Goal

Make resource paths, authorization rules, and service dependencies easy to identify in every backend controller.

## Problems

- `CurrentUserController` reads the current user's profile directly from `UserRepository`.
- Access management and project chat controllers repeat full resource paths.
- `UserController` serves both the role catalog and user administration.
- Several controllers repeat the same authorization rule on every endpoint.

## Requirements

- Move the current user's profile lookup into the access service layer.
- Keep HTTP response headers in the controller.
- Group endpoints by resource, including separate mappings for the role catalog and user administration.
- Declare the shared resource path with class-level `@RequestMapping`.
- Use relative method mappings under that path.
- Declare a shared authorization rule with class-level `@PreAuthorize`.
- Keep method-level authorization where rules differ by endpoint.

## Constraints

- Preserve HTTP methods, paths, parameters, media types, status codes, response bodies, and headers.
- Preserve authentication, CSRF protection, and all permission checks.
- Leave request parsing, pagination, and business rules unchanged.
- Add no dependencies.

## Acceptance Criteria

- [ ] No application controller accesses a repository directly.
- [ ] Each resource has a class-level mapping and no method mapping repeats the API prefix.
- [ ] Controllers with one authorization rule declare it once at class level.
- [ ] Project operations with different permissions retain their individual authorization checks.
- [ ] An authenticated `GET /api/v1/me` returns the same profile with `Cache-Control: no-store`.
- [ ] An unauthenticated `GET /api/v1/me` still returns 401.
- [ ] The role catalog and user administration endpoints retain their existing access restrictions.
- [ ] Project chat and investigation messages still support both JSON and event-stream responses.
- [ ] Backend verification passes, including the affected authentication and authorization tests.
