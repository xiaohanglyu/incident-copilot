# 001-005 - Consolidate Flyway Migrations

## Goal

Initialize an empty PostgreSQL 18.7 database with the current schema in one Flyway migration.

## Requirements

- Replace V1–V8 in `backend/src/main/resources/db/migration/` with `V1__init.sql`.
- Create objects under their final names with their current definitions and seed the four roles directly.
- Replace tests tied to intermediate schema versions with fresh initialization and schema behavior tests.
- Remove obsolete PostgreSQL 17.2 upgrade fixtures and scripts.
- Update setup and testing documentation to describe the new starting point.

## Constraints

- Proceed only before the first release and after confirming that no database needs an in-place upgrade from the old history.
- Never reset a database or rewrite Flyway history automatically.
- Keep startup validation enabled and automatic baselining disabled.
- After the first release, freeze V1 and add schema changes as V2, V3, and so on.

## Acceptance Criteria

- [ ] First startup on an empty database records exactly one successful migration, `V1__init.sql`.
- [ ] A schema comparison against a separate database initialized through the original V8 finds no differences in the ten application tables, columns, defaults, constraints, indexes, functions, or triggers.
- [ ] The seeded roles are global `ADMIN` and project-scoped `PROJECT_OWNER`, `ON_CALL_ENGINEER`, and `STAKEHOLDER`.
- [ ] Restarting the backend applies no migrations and preserves existing rows.
- [ ] Startup against the original V8 database fails validation without changing its data or migration history.
- [ ] A failed initialization leaves no partial application schema and prevents startup.
- [ ] `mvn -f backend/pom.xml verify` passes with Docker available.
