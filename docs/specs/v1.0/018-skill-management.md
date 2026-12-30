# 018 - Skill Management

## Background

Projects share investigation procedures but need different service checks. A project owner needs to review a change to a shared procedure before adopting it.

## Goal

Let admins maintain reusable global skills and project owners compose versioned investigation instructions for their projects.

## Non-Goals

- Nested references, references between projects, dynamic version labels, and automatic upgrades.
- Drafts, publication workflows, restoration, and editing historical versions.
- Directory uploads, scripts, supporting files, and executing instructions in the editor.

## Requirements

### Functional Requirements

| Action | Admin | Project Owner | On-call Engineer | Stakeholder |
| --- | --- | --- | --- | --- |
| Manage and export global skills | Yes | No | No | No |
| Browse enabled global skills for selection | Yes | Yes | No | No |
| Create, import, edit, upgrade, roll back, export, enable, disable, or delete project skills | All projects | Own projects | No | No |
| Inspect project skills, previews, and history | All projects | Own projects | Assigned projects | No |

- Use Admin → Global Skills and Project → Skills with shared list and editor components.
- Seed General Incident Investigation, Database Troubleshooting, Kubernetes Troubleshooting, High Latency Investigation, and Deployment Regression once. Admins can manage them like any other global skill.
- Let a project owner write an independent skill, adopt a global skill unchanged, or combine multiple global skills with optional local instructions.
- Show the selected and latest global versions side by side. Let managers upgrade individual references manually.
- Allow drag-and-drop ordering and preview of the complete instructions before saving.
- Support single-file SKILL.md import and export for current and historical versions.

### Non-Functional Requirements

- Enforce MANAGE_SKILLS and current project membership on the backend. Only admins may maintain disabled projects.
- Commit a version and its ordered references together. Check the expected revision on changes.
- Sanitize rendered previews. Treat imported content as text and exclude internal identifiers and permissions from exports.

## Constraints

- Use a stable lowercase kebab-case name unique within its global or project scope. Allow edits to the display name and description.
- Require a nonblank description and nonempty effective instructions.
- Global skills contain their own instructions. Each project version may reference each global skill at most once.
- Recommended tools are optional hints. They grant no permission and unavailable hints do not prevent use.
- Disabling or deleting a global skill blocks new references and upgrades. Existing pins remain usable.

## Proposed Design

### Management views

| Tab | Contents |
| --- | --- |
| Overview | Name, display name, description, state, current version, and recommended tools |
| Instructions | Markdown editor, ordered pins, and available upgrades |
| Preview | Read-only combined instructions with source and version labels |
| Versions | Numbered history with author, time, view, rollback, and export |

### Records

```mermaid
erDiagram
    project |o--o{ skill : "owns project skills"
    skill ||--|{ skill_version : records
    skill_version ||--o{ skill_reference : "owns ordered references"
    skill_version ||--o{ skill_reference : "is pinned by"
```

| Record | Stored information |
| --- | --- |
| skill | Stable ID, immutable name, nullable project_id for global scope, enabled, deleted_at, current version, optimistic revision, audit fields |
| skill_version | Skill ID, sequential version number, display name, description, Markdown, recommended tool names, author, and creation time |
| skill_reference | Owning project skill version, referenced global skill version, and unique position within the owner |

Resolve pins in saved order, then append local instructions. Preserve section boundaries and deduplicate recommended tools in first-seen order.

```mermaid
flowchart LR
    A["Database v2"] -->|First pin| C["Order investigation v1"]
    B["Kubernetes v1"] -->|Second pin| C
    D["Local order checks"] -->|Append last| C
    C --> E[Preview]
    C --> F[Standalone SKILL.md]
    G["Database v3"] -.->|Manual upgrade| H["Order investigation v2"]
    C -->|Keep second pin and local checks| H
```
An unchanged adoption copies the initial name and description and pins the selected version. Project metadata remains editable.

### Lifecycle

| Event | Outcome |
| --- | --- |
| Create | Enable and save immutable v1. |
| Save content, metadata, order, or a pin change | Append one version and keep the enabled state. An enabled skill uses the new version immediately. |
| Enable or disable | Change availability without creating a version. |
| Roll back | Append a version with the selected content, metadata, tools, and exact historical pins. |
| Soft-delete | Remove from ordinary access and selection. Retain version history for existing pins and execution records. |

Retaining a pin or restoring the same project's historical composition preserves its original reference. Selecting a different version requires an enabled global skill.

### File exchange

- Parse a single UTF-8 SKILL.md with YAML frontmatter containing name and description followed by a Markdown body.
- Use Spring AI Agent Utils 0.13.0 for supported Markdown parsing. Accept name and description as single-line scalars. Validate required fields explicitly and report unsupported metadata before saving.
- On a name collision offer rename or explicit import as a new version. Never silently replace content or references.
- Export the selected version's name, description, and expanded Markdown in order. Reimport as standalone content without reconstructing links.

### API

Use `/api/v1/skills` for global management and `/api/v1/projects/{projectId}/skills` for project management.
Use JSON, direct success payloads, and `ApiError`. Paginate lists with zero-based pages, default size 10, maximum 100.

| Method | Relative path | Contract |
| --- | --- | --- |
| GET, POST | Collection root | List scoped skills or create a skill with metadata, instructions, recommendedTools, and ordered references. |
| GET, PATCH, DELETE | /{skillId} | Read details, save edits or state changes, or soft-delete. |
| GET | /global-options (project scope) | List eligible global versions for the project editor. |
| GET | /{skillId}/versions | List immutable versions. |
| GET | /{skillId}/versions/{versionId} | Read a specific version and its pins. |
| POST | /{skillId}/versions/{versionId}/rollback | Append the selected version as the new current version. |
| POST | /preview | Resolve proposed content without persisting changes. Check references as on save. |
| POST | /import | Validate Markdown text and the explicit create or replacement choice. |
| GET | /{skillId}/export | Return filename and expanded Markdown text for the current or requested versionId. |

## Failure Handling

| Scenario | Expected Behavior |
| --- | --- |
| Unsupported file, invalid name, empty content, nested or repeated reference | Return 400 with the offending field. |
| Insufficient privileges or mismatched project | Return 403 for denied actions or 404 for out-of-scope resources. |
| Duplicate name, stale revision, or reference disabled during editing | Return 409 without committing a partial version. |

## Acceptance Criteria

- [ ] A project owner can adopt a seeded skill without writing local instructions.
- [ ] A global edit leaves an existing project preview unchanged until an explicit upgrade.
- [ ] Saving an upgrade creates one project version and retains local instructions.
- [ ] Reordering two references changes preview and export in the same order.
- [ ] Repeating a global skill through two different versions fails validation.
- [ ] Disabling a global skill blocks new adoption while an existing pin still resolves.
- [ ] A rollback restores the historical pins and tools in a new version.
- [ ] Toggling availability leaves the version count unchanged.
- [ ] A stale edit cannot overwrite another manager's changes.
- [ ] An on-call engineer can view project history but cannot export or edit it.
- [ ] A stakeholder cannot preview project content by ID.
- [ ] Exporting and importing a composite skill into another project produces independent instructions without a cross-project reference.

## Open Questions

None

## References

- [Access Management](003-access-management.md)
- [Spring AI Agent Utils 0.13.0](https://github.com/spring-ai-community/spring-ai-agent-utils/tree/v0.13.0)
