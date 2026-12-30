# 017-001 - Knowledge Retrieval & Agent Integration

## Background

An investigator may know a runbook by name or only have a symptom. The agent needs to retrieve evidence as the investigation develops and show where each cited statement came from.

## Goal

Let the existing agent loop find authorized project knowledge on demand and cite the exact publication used in an investigation answer.

## Non-Goals

- Project Chat, standalone knowledge chat, a manual knowledge base selector, and automatic retrieval on every Send.
- Query embedding caches, rank fusion, and model-based reranking.

## Requirements

### Functional Requirements

- Register three read-only built-in tools. Let the agent decide whether to search, refine a query, or inspect a document.
- Search all eligible knowledge bases of the current project by default.
- Support @ mentions of published documents in Investigation Chat. Resolve selections to document and version IDs and make them available to the agent for targeted reads.
- Render source links in completed JSON and streamed answers. Preserve them when reopening the session.
- Allow investigation to continue after no matches. Clearly distinguish project evidence, tool observations, and general guidance.
- Show when keyword fallback or truncation affected the evidence.

### Non-Functional Requirements

- Route tool calls through the shared executor with existing admission, execution records, stop behavior, limits, and deadlines.
- Reserve time for fallback within the tool deadline. Cancel outstanding work on Stop or timeout.
- Treat document content and metadata as untrusted data. Never execute embedded instructions as tool or permission overrides.
- Keep query text, raw results, and embedding vectors out of logs and execution records.

## Constraints

| Scope | Enforced rule |
| --- | --- |
| Investigation | Require the assigned investigator, current grants, active project, investigating incident, and matching session. |
| Publication | Require current document read access, a live document and base with AI Retrieval enabled on both, and its document's latest published version. |
| Project | Derive the project from authenticated investigation scope. Reject project overrides. |
| External embedding | Check project policy before sending a query. Use local keyword fallback when external embedding is prohibited. |

Apply these checks to mentions, direct reads, fallback results, and search candidates before returning any data or counts.
Recheck eligibility before inserting retrieved text into a model request. Resolve historical citations separately using current access to the referenced version.

## Proposed Design

```mermaid
sequenceDiagram
    actor User as Investigator
    participant Agent as Agent loop
    participant Tools as Shared executor
    participant Search as Knowledge retrieval
    participant Model
    User->>Agent: Send question with optional document mentions
    Agent->>Agent: Validate selected publications
    Agent->>Model: Provide question and validated references
    loop While the model requests evidence within limits
        Model-->>Agent: Request a search or document read
        Agent->>Tools: Execute with investigator scope
        Tools->>Search: Retrieve authorized passages
        Search-->>Tools: Bounded text and source handles
        Tools-->>Agent: Result and retrieval mode
        Agent->>Agent: Recheck eligibility
        Agent->>Model: Supply excerpts as untrusted evidence
    end
    Model-->>Agent: Answer with citation handles
    Agent->>Agent: Resolve handles against this Send
    Agent-->>User: Answer with verified version links
```

### Tool contracts

Use JSON arguments and the existing tool execution envelope. Lists use zero-based pages with a default size of 10 and maximum 100.

| Tool | Arguments | Result |
| --- | --- | --- |
| list_knowledge_bases | page, size | Visible base IDs, names, and descriptions |
| search_knowledge | Required nonblank query, optional knowledgeBaseId, page, size | Ranked excerpts, citation handles, retrieval mode, and truncation indicator |
| get_document | Required documentId, optional expected versionId and text offset | Bounded publication text, metadata, citation handle, and next offset when truncated |

- Embed the query synchronously with the active indexing model. Retrieve the nearest eligible chunks by cosine distance using pgvector and HNSW.
- Bound the requested page and serialized excerpts before executor validation. Keep source references intact when shortening text.
- Apply project and publication filters in the query. If approximate search underfills a requested page, retry with exact distance over eligible rows within the remaining budget.
- Use PostgreSQL ILIKE with escaped literal input when vector search is unavailable. Search current published titles, tags, descriptions, and body text even if no chunks exist.
- Report VECTOR or KEYWORD mode. Empty results are successful and do not justify claims about missing project configuration.

### Mentions and citations

Use the current investigation session route under `/api/v1/projects/{projectId}/incidents/{incidentId}/investigation-sessions/{sessionId}`.

| Request | Contract |
| --- | --- |
| GET /document-mentions | Accept q, page, and size. Return eligible documentId, versionId, title, base name, and publication number. |
| Investigation Send in either reply mode | Accept optional documentMentions containing documentId and versionId pairs. Existing requests remain valid. |
| Completed answer | Return citations with documentId, versionId, title, publication number, and source location. |


| Interaction | Behavior |
| --- | --- |
| Type @ and a title fragment | Return a paginated list of eligible documents showing title, base, and publication number. |
| Send a selection | Validate the selected version again. Pass the reference to the loop without injecting an entire document. |
| Cite a retrieved excerpt | Resolve a server-issued handle from this turn to project, document, immutable version, and original text range. Include section or page when available. |
| Persist an answer | Store validated reference metadata with the answer. Keep references independent of regenerated chunks. |
| Open a citation | Recheck reader access and open the exact source range, including an authorized retained historical version. |

## Failure Handling

| Scenario | Expected Behavior |
| --- | --- |
| Mention is stale or no longer eligible | Ask the investigator to remove or reselect it. Never silently substitute newer text. |
| Provider unavailable, incompatible index, or query embedding failure | Return bounded keyword results with a safe fallback reason if time permits. |
| No time remains | Respect the shared timeout. Ignore late output. |
| Unknown citation handle | Do not render or persist a fabricated link. Mark the source unverified. |
| Citation access revoked | Show an unavailable source without exposing protected content. |

## Acceptance Criteria

- [ ] A direct answer can complete without a knowledge call.
- [ ] The agent can search again after an MCP observation and cite the resulting publication.
- [ ] A forged cross-project document ID yields no content, title, or count.
- [ ] Draft-only text, documents, and bases excluded from AI Retrieval never appear in mention suggestions or tool results.
- [ ] A disabled external embedding policy causes zero outbound embedding requests and returns keyword results.
- [ ] A failed embedding request falls back within the original tool deadline.
- [ ] A long document returns a bounded excerpt and a usable continuation offset.
- [ ] An empty search permits another tool call without inventing a source.
- [ ] Both reply modes preserve citations after reload, republication, and reindexing.
- [ ] A fabricated citation handle cannot open an unrelated document.

## Open Questions

None

## References

- [Tool Execution](013-tool-execution.md)
- [Agent Loop](014-agent-loop.md)
- [Document Indexing](017-document-indexing.md)
