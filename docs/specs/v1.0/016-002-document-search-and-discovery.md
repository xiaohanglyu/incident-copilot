# 016-002 - Document Search & Discovery

## Background

An engineer may know an error message or service name without knowing which knowledge base holds the runbook.

## Goal

Let project members find and read authorized documents across their project using keywords and filters.

## Non-Goals

- Cross-project search, semantic retrieval, dedicated search services, and knowledge chat.
- Searching historical versions or providing bulk move, publish, and delete actions.

## Requirements

### Functional Requirements

- Open Project → Knowledge on All Documents with knowledge bases on the left and a paginated document list on the right.
- Show visible document counts beside All Documents and each base.
- Let users search titles, descriptions, tags, and body text across the project or within one base.
- Offer filters for knowledge base, type, tags, source, and status. Hide the draft option from readers.
- Show title, type, publication number when available, and last update time for the visible copy.
- Reset pagination on search, filter, or base changes. Provide a clear-filters action.
- Open a dedicated document page with Content, Details, and Versions tabs.

| Tab | Contents |
| --- | --- |
| Content | Preview the selected copy and offer its original file when available. |
| Details | Show metadata, source, author, and update time. Show draft processing state to managers. |
| Versions | List publications with actions to view, download when available, or roll back when permitted. |

### Non-Functional Requirements

- Use PostgreSQL for keyword matching, including stored text extracted from uploaded files.
- Apply access and visibility rules before matching, counting, ordering, and pagination.
- Use a stable order by visible update time descending and document ID as a tie-breaker.

## Constraints

| Role | Search scope |
| --- | --- |
| Admin | All documents in the selected project, including drafts |
| Project Owner | All documents in an owned active project, including drafts |
| On-call Engineer | Published content and metadata in an assigned active project |
| Stakeholder | No document search or browsing |

- Exclude soft-deleted bases and documents from results and counts.
- Include documents and knowledge bases with AI Retrieval turned off in human search.
- Check access again on detail and version requests.

## Proposed Design

```mermaid
flowchart TD
    A[Documents in authorized project scope] --> B{Can read drafts?}
    B -->|Yes| C[Working copies]
    B -->|Yes| D[Current publications]
    B -->|No| D
    C --> E[Apply query and all filters to each visible copy]
    D --> E
    E --> F[Group matches by document ID]
    F --> G[Count distinct documents]
    F --> H[Sort by visible update time and ID]
    H --> I[Page of document summaries]
```

Extend `GET /api/v1/projects/{projectId}/documents`. Return a JSON page of visible summaries and an authorized total.
Use `ApiError` for failures.

| Query parameter | Meaning |
| --- | --- |
| q | Case-insensitive literal keyword or phrase in any searchable field. Blank returns all eligible documents. |
| knowledgeBaseId | Restrict to one base. Omit for All Documents. |
| type | One predefined document type. |
| tags | Repeated values. Match all selected tags. |
| source | MANUAL or UPLOAD |
| status | DRAFT for unpublished documents or PUBLISHED for documents with a current publication |
| page, size | Zero-based offset pagination. Default size 10, maximum 100. |

Combine supplied filters with AND. Match all criteria against the same visible copy.
For managers, search both the current publication and working copy. Show one row per document and identify a draft match.
Keep the parent document's status PUBLISHED when it has unpublished changes.
Readers see only the published title, body, tags, timestamps, and version number.

## Failure Handling

| Scenario | Expected Behavior |
| --- | --- |
| Invalid filter or page | Return 400 and identify the invalid parameter. |
| Missing project access | Return 403 without counts or suggestions. |
| Base outside the selected project | Return 404 without searching another project. |
| No matches | Return an empty page and offer to clear filters. |
| Document removed after search | Show that it is unavailable and refresh the list. |

## Acceptance Criteria

- [ ] All Documents includes results from two bases in the same project.
- [ ] Selecting a base narrows results without exposing content from another project.
- [ ] A keyword found only in a description, tag, Markdown body, or extracted file text can locate the document.
- [ ] A combined type, tag, source, and status query returns only matching documents.
- [ ] A published document with matching draft and published text appears once for a manager.
- [ ] An on-call engineer searching a draft-only phrase sees no match or count change.
- [ ] A pending draft edit does not change the ordering of published results for readers.
- [ ] A document or base excluded from AI Retrieval remains searchable by authorized readers.
- [ ] Equal update times produce stable pages without duplicate results.
- [ ] Revoking access between a search and opening a result prevents the detail view from loading.

## Open Questions

None

## References

- [Knowledge Base & Document Management](016-knowledge-base-and-document-management.md)
- [Document Upload & Processing](016-001-document-upload-and-processing.md)
