# 016 - Knowledge Base & Document Management

## Background

Project owners maintain runbooks and service knowledge. Engineers investigating an incident need a stable published document while an owner prepares changes.

## Goal

Let project teams organize, publish, and revise Markdown documents while preserving the exact versions used in investigations.

## Non-Goals

- Global knowledge bases, cross-project sharing, folders, and document-specific access lists.
- File ingestion, keyword search, indexing, and AI retrieval execution.
- Autosave, collaborative editing, a recycle bin, and a separate activity log.

## Requirements

### Functional Requirements

| Action | Admin | Project Owner | On-call Engineer | Stakeholder |
| --- | --- | --- | --- | --- |
| Manage bases, drafts, and publications | All projects | Own projects | No | No |
| Read published documents and version history | All projects | Own projects | Assigned projects | No |
| Read unpublished changes | All projects | Own projects | No | No |

- In Project → Knowledge, let managers create multiple named knowledge bases with optional descriptions. Start projects with no bases.
- Let managers rename bases and toggle AI Retrieval independently for each base and document. Both default to enabled.
- Show the number of affected documents and require confirmation before deleting a base.
- Let managers create and manually save Markdown drafts with live preview. Warn before leaving with unsaved edits.
- Require a title and one type. Support an optional description and free-form tags.
- Offer Architecture, Runbook, Troubleshooting, API Documentation, Deployment, Postmortem, and General. Default to General.
- Let managers publish, move, roll back, and soft-delete individual documents.
- Show publication number, author, and time in version history. Let readers open a specific publication.

### Non-Functional Requirements

- Recheck current roles and stored project relationships for every operation. Use `MANAGE_DOCUMENTS` for changes.
- Only admins may maintain disabled projects. Suspend AI access while a project is disabled.
- Sanitize rendered Markdown, including live previews.
- Record creation, update, and publication actors and timestamps.

## Constraints

- Each document belongs to one base. Keep its source fixed throughout its lifetime.
- Enforce case-insensitive uniqueness for active base names per project and document titles per base.
- Reserve both current and pending titles against other documents while a draft exists.
- Only the latest published version of a live, enabled document in a live, enabled base can enter new AI retrieval results.
- Preserve the exact version behind existing citations. Recheck access when resolving a citation.

## Proposed Design

```mermaid
erDiagram
    project ||--o{ knowledge_base : owns
    knowledge_base ||--o{ document : contains
    document ||--o| document_draft : edits
    document ||--o{ document_version : retains
    document |o..o| document_version : "selects as current"
```

| Entity | Stored information |
| --- | --- |
| knowledge_base | Project, name, description, enabled flag, revision, audit fields, deletion time |
| document | Project, base, source, current publication reference, enabled flag, revision, audit fields, deletion time |
| document_draft | One mutable working copy per document with title, description, type, tags as TEXT[], body as TEXT, revision, and audit fields |
| document_version | Immutable content and metadata, document ID, publication number, publisher, and publication time |

Use project-scoped foreign keys. Keep optimistic lock revisions separate from publication numbers.
Derive publication status from the current publication reference. A published document may also have a draft.

| Action | Result |
| --- | --- |
| Create | Save the first draft as DRAFT. |
| Edit | Save a working copy without replacing the current publication. |
| Publish | Atomically append the next numbered version starting at 1, point to it, and clear the draft. Status becomes PUBLISHED. |
| Roll back | Copy a historical publication into a new numbered publication. Preserve the original history. |
| Enable or disable | Change AI eligibility only. Preserve publication, draft, human access, and version number. |
| Move | Change the base within the project. Keep the ID, draft, history, and citations. Apply destination retrieval rules immediately. |
| Delete | Mark the document or the base and its documents deleted. Exclude them from ordinary access and new retrieval. Retain versions for authorized citations. |

All routes below use `/api/v1/projects/{projectId}`. Return JSON payloads directly and errors as `ApiError`.
Use zero-based offset pagination for all lists with default size 10 and maximum 100.

| Method | Path | Contract |
| --- | --- | --- |
| GET, POST | /knowledge-bases | List visible bases or create one with name, description, and enabled. |
| GET, PATCH, DELETE | /knowledge-bases/{knowledgeBaseId} | Inspect document count, update settings, or soft-delete the base. |
| GET, POST | /documents | List documents by knowledgeBaseId or create a manual draft. |
| GET, PATCH, DELETE | /documents/{documentId} | Read the visible document, change knowledgeBaseId or enabled, or soft-delete. |
| GET, PUT | /documents/{documentId}/draft | Read or save the working copy with its expected revision. |
| GET, POST | /documents/{documentId}/versions | List history or publish the expected draft revision. |
| GET | /documents/{documentId}/versions/{versionId} | Read the specified publication. |
| POST | /documents/{documentId}/versions/{versionId}/rollback | Create a publication from that version. |

## Failure Handling

| Scenario | Expected Behavior |
| --- | --- |
| Missing permission | Return 403 before exposing content. |
| Resource outside the specified project or version outside the document | Return 404. |
| Stale revision or conflicting title on save, move, or rollback | Return 409 without overwriting work. Offer reload or rename as appropriate. |
| Rollback with pending edits | Return 409 and preserve the draft. |
| Publication or cascade fails | Roll back the entire change. |

## Acceptance Criteria

- [ ] A new project has no knowledge bases until a manager creates one.
- [ ] Two projects can each contain Operations. A second operations in either project is rejected.
- [ ] An on-call engineer can read v1 while the owner edits its title and body in a private draft.
- [ ] A stakeholder cannot open a published version by ID.
- [ ] A stale save cannot overwrite another manager's changes.
- [ ] Repeated draft saves followed by one publication create one history entry.
- [ ] Rolling back v2 to v1 creates v3 with v1 content and metadata.
- [ ] Disabling one published document preserves its draft, version number, and human visibility without affecting sibling documents.
- [ ] Enabling a document in a disabled base leaves it excluded from AI retrieval.
- [ ] Moving to a base with AI Retrieval off preserves human access and version IDs.
- [ ] A cross-project move fails without changing the document.
- [ ] A confirmed base deletion hides all contained documents while an authorized existing citation still resolves to its original version.
- [ ] A script in a Markdown draft cannot execute in preview or published content.

## Open Questions

None

## References

- [Access Management](003-access-management.md)
- [Database conventions](../../database.md)
