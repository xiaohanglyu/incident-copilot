# 004 - Access Control

## Goal

Use one project-wide incident read check for individual incidents and their investigations.

## Problems

- Incident management and investigation chat each load project access and reject shared-only visibility.
- A change in one copy can expose different resource information through the two paths.

## Requirements

- Place the project-wide read decision in the incident access layer.
- Use it before looking up individual incidents for details, timelines, edits, and investigations.
- Keep list visibility separate from the single-incident check.
- Retain independent checks for investigation history, assignment, and write permissions.

## Constraints

- Use current grants and project status on each request.
- Preserve the existing order of access checks, resource lookups, and locks.
- Keep the permission matrix and sharing behavior unchanged.

## Acceptance Criteria

- [ ] Incident and investigation services use the same project-wide read decision.
- [ ] A project-wide reader can open incident details and the timeline.
- [ ] A shared-only stakeholder receives an empty incident page with zero totals.
- [ ] The same stakeholder receives 403 for individual incidents and investigation history, even with a guessed ID.
- [ ] An admin can read incidents in a disabled project while a non-admin member cannot.
- [ ] An unknown project returns 404 to an admin and 403 to a caller without global read access.
- [ ] Removing the last qualifying role blocks the next protected read in the same session.
- [ ] Project-wide read access alone does not authorize sending investigation messages.
