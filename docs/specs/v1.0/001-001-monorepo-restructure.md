# 001-001 - Monorepo Restructure

**Parent spec** [001 Backend Foundation](001-backend-foundation.md)

## Goal

Give the Spring Boot backend an independent build directory before adding
the React frontend and Fault Lab.

## Requirements

- Move the Maven project and its source tree into `backend/`.
- Keep Compose, the shared local environment file, Keycloak realm,
  Postman collection, documentation, and CI workflows at the repository root.
- Update local startup instructions, CI, and coverage report paths.

## Constraints

- Preserve Java packages, HTTP contracts, and existing Flyway migrations.
- Keep the backend build independent of frontend tooling and assets.

## Acceptance Criteria

- [ ] Run `mvn verify` in `backend/` or `mvn -f backend/pom.xml verify` from the root.
- [ ] The local backend and Compose use the same root `.env`.
- [ ] Integration tests use the same Keycloak realm definition as Compose.
- [ ] CI runs the backend build and collects `backend/target/site/jacoco`.
