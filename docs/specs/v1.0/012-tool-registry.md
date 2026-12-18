# 012 - Tool Registry

## Goal

Let admins inspect all registered tools and let project owners and on-call engineers see which tools are available in their projects.

## Requirements

### Built-in tools

- Automatically register built-in tools defined in the Java backend at startup.
- Each definition declares a unique name, description, input schema, required execution permissions, and risk level.
- Record the source and availability of each tool.

### Initial tool definitions

Register six tools with source `Built-in` and risk level `READ_ONLY`.
Each declares `CONTINUE_INVESTIGATION` on the current incident as a prerequisite.

| General tool | Inputs | Expected result |
| --- | --- | --- |
| `get_current_time` | Optional `timeZone` | Current time with UTC offset in ISO 8601 format |
| `calculate` | Required `expression` string limited to decimal numbers, parentheses, and `+`, `-`, `*`, `/` | Numeric result |
| `convert_timestamp` | Required `timestamp` as integer Unix seconds or an ISO 8601 string with an offset, optional `timeZone` | The same instant in Unix seconds and ISO 8601 with the requested offset |

Use IANA time zone names for `timeZone`. Default to UTC.

| Incident tool | Inputs | Expected result |
| --- | --- | --- |
| `get_incident` | Required `incidentId` (UUID) | Report details and current status of the selected incident |
| `search_incidents` | Required nonblank `query` string, optional `page` and `size` | Matching incident summaries with `incidentId`, newest first |
| `get_incident_timeline` | Required `incidentId` (UUID), optional `page` and `size` | Events ordered by version, including timestamps and status changes |

- Incident tools also require `VIEW_INCIDENT` for each returned incident in the current investigation's project.
- Match `query` against an exact incident number or a case-insensitive title substring.
- Use the catalog pagination rules for search results and timeline events.
- Reject undeclared inputs in every schema, including caller-supplied `projectId`.

### Catalog permissions

Add two viewing permissions to the existing access policy. Keep integration management separate.

| Permission | Admin | Project Owner | On-call Engineer | Stakeholder |
| --- | --- | --- | --- | --- |
| `VIEW_TOOL_REGISTRY` | Global | — | — | — |
| `VIEW_PROJECT_TOOLS` | All projects | Assigned project | Assigned project | — |
| `MANAGE_TOOL_INTEGRATIONS` (existing) | Global | — | — | — |

- Check current grants on the backend for every request.
- Admins can inspect projects without membership. Only admins can inspect disabled projects.
- Catalog access grants no permission to execute a tool or change an integration.

### Read-only catalogs

| Page | GET endpoint | Required permission | Included tools |
| --- | --- | --- | --- |
| Admin → Tools | `/api/v1/tools` | `VIEW_TOOL_REGISTRY` | All registered tools, including unavailable ones |
| Project → Tools | `/api/v1/projects/{projectId}/tools` | `VIEW_PROJECT_TOOLS` in the requested project | Only tools available to that project |

- Show navigation only for authorized scopes.
- Show each tool's name, description, source, availability, and risk level.
- Let viewers inspect input names, types, required fields, and execution permissions from the list.
- Clear the previous project's tools when switching projects.
- Filter by scope before counting, sorting by name, and paginating.
- Default to `page=0&size=10`. Require a nonnegative page and a size from 1 to 100.
- Return `ApiError` for invalid pagination (400), missing sessions (401), and insufficient permissions (403).

## Constraints

- Exclude credentials and private connection settings from catalog responses.
- Exclude tool creation, editing, enablement, disablement, execution, and external tool discovery.

## Acceptance Criteria

- [ ] The default registry contains each of the six initial tools exactly once with risk level `READ_ONLY`.
- [ ] The time schema accepts an empty object. Timestamp conversion requires a timestamp.
- [ ] The calculator schema rejects function calls such as `eval(1)`.
- [ ] The search schema rejects a blank query and a caller-supplied project ID.
- [ ] Both incident detail and timeline schemas accept the incident ID returned by search.
- [ ] Only the three incident tools list `VIEW_INCIDENT` alongside `CONTINUE_INVESTIGATION`.
- [ ] An admin can inspect an unavailable built-in tool in the global catalog.
- [ ] An admin without membership can open a project's tool list.
- [ ] A project owner can inspect a tool's required inputs without integration management permission.
- [ ] An on-call engineer can view the project catalog and receives 403 from the global endpoint.
- [ ] A project owner sees no global Tools link and receives 403 from the global endpoint.
- [ ] A stakeholder with a shared incident receives 403 from both catalogs.
- [ ] A user who owns project A and has only stakeholder access in B sees no tools from A after switching to B.
- [ ] Replacing the project ID with one outside the caller's grants returns 403.
- [ ] Removing the caller's last qualifying project role blocks the next request in the same session.
- [ ] A tool unavailable to a project appears in neither its page content nor its totals.
- [ ] An authorized project with no available tools shows an empty list.
