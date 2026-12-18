# 007 - Tool Registry

## Goal

Keep each built-in tool’s input contract in one place and separate registration from catalog queries.

## Problems

- Built-in definitions repeat fields for time zones, incident IDs, and pagination.
- A custom validator interprets the schema separately from the code that declares it.
- The registry also looks up projects, reads pagination parameters, and builds API responses.

## Requirements

- Use one input contract per tool for both published schemas and input validation.
- Share identical field constraints and permission declarations across tools.
- Validate definitions, duplicate names, and disabled tool names at startup.
- Keep registration, lookup, and configured availability independent of project queries and HTTP response types.
- Resolve catalog scope before counting and paging results.

## Constraints

- Preserve all six tool names, descriptions, schema semantics, and permission targets.
- Keep the existing disabled-tool configuration and startup failure behavior.
- Keep catalog authorization independent of execution permissions.
- Exclude execution, external discovery, and changes to catalog endpoints.

## Acceptance Criteria

- [ ] Registration requires neither project administration nor catalog request parameters.
- [ ] Duplicate names and unknown disabled names each prevent startup.
- [ ] The default catalog lists six distinct `BUILT_IN`, `READ_ONLY` tools in name order.
- [ ] All six require `CONTINUE_INVESTIGATION` on the current incident.
- [ ] Only the three incident tools require `VIEW_INCIDENT` on returned incidents.
- [ ] Every contract rejects undeclared fields, including `projectId`.
- [ ] `get_current_time` accepts an empty object.
- [ ] `convert_timestamp` accepts integer seconds and offset timestamps and rejects a missing timestamp.
- [ ] `calculate` rejects `eval(1)`.
- [ ] `search_incidents` rejects blank queries.
- [ ] Incident details and timeline accept the same incident UUID.
- [ ] Search and timeline reject negative pages and sizes outside 1–100.
- [ ] A disabled tool remains visible as unavailable to admins and contributes nothing to project totals.
- [ ] Catalog tests cover a project with no available tools.
