# 017-002 - Hybrid Search

## Background

A runbook may describe a timeout in different words while containing an exact exception name. Either clue can lead to the relevant passage.

## Goal

Combine literal and semantic matches in one ranked result for the existing search_knowledge tool.

## Non-Goals

- A separate search service, BM25, language-specific tokenizers, and a reranking model.
- Changes to manual document search, direct document reads, or the agent loop.

## Requirements

### Functional Requirements

- Run lexical and vector retrieval for the same query and eligible scope when both are available.
- Rank exact technical identifiers alongside semantically related passages.
- Merge duplicate passages and retain the original version and location for citations.
- Report HYBRID when both searches complete, VECTOR or KEYWORD when only one succeeds, and a safe reason for degradation.

### Non-Functional Requirements

- Share one tool deadline, cancellation signal, and response size limit across both searches.
- Return a stable order for fixed candidate lists.
- Keep query text, document content, and vectors out of diagnostics.

## Constraints

- Enforce the current investigator, project, document read permissions, publication version, and both document and base AI Retrieval settings on both branches.
- Never send externally restricted queries to a remote embedding service.
- A permission denial or cancellation stops the entire search. Never treat it as a branch outage.

## Proposed Design

```mermaid
flowchart TD
    A[Authorized query] --> B[Literal matches]
    A --> C[Cosine neighbors when permitted]
    B --> D{Successful branches}
    C --> D
    D -->|Both| E[Group by version and source range]
    E --> F[Sum reciprocal ranks and sort]
    D -->|One| G[Keep its order and report fallback]
    D -->|Neither| H[Record one failed or timed-out call]
    G --> I[Page and bound cited excerpts]
    F --> I
```

| Stage | Behavior |
| --- | --- |
| Lexical | Match the literal query and distinct whitespace-separated terms with PostgreSQL ILIKE. Escape wildcard characters. Preserve punctuation within identifiers. |
| Lexical ordering | Prefer full phrase matches, then more distinct matching terms, then stable source order. Use bounded published text excerpts when chunks are unavailable. |
| Vector | Rank compatible, eligible chunks by ascending cosine distance. |
| Candidate selection | Request both ranked lists from their first result up to a shared depth fixed across pages. Default to 20 per branch and report truncation when more matches exist. |
| Fusion | Use reciprocal rank fusion (RRF) with one-based ranks and a configurable default constant of 60. |
| Response | Sort by descending fused score, then version ID and text range. Page the merged list and enforce the excerpt budget. |

For each distinct passage, sum `1 / (60 + rank)` over the lists containing it when using the default constant.
Use only the best rank per branch for a given version and original source range. Missing ranks contribute zero.
Fuse before paging. Preserve separate passages from the same document.

### Tool contract

| Tool | Request | Response |
| --- | --- | --- |
| search_knowledge | Existing query, optional knowledgeBaseId, page, size | Existing excerpts, citation handles, mode, fallback reason when applicable, and truncation indicator |

## Failure Handling

| Scenario | Expected Behavior |
| --- | --- |
| One branch succeeds with no matches | Use the other list without inventing a rank. |
| Embedding is prohibited or unavailable | Run lexical retrieval only. |
| Lexical search fails independently | Return eligible vector results if available within the deadline. |
| Both branches succeed with no matches | Return an empty successful result. |
| Neither branch can complete | Record one failed or timed-out tool execution. |

## Acceptance Criteria

- [ ] An exact exception name absent from vector candidates can surface through lexical retrieval.
- [ ] A paraphrased passage with no literal match can surface through vector retrieval.
- [ ] A passage ranked second and third scores 1/62 + 1/63 with default settings and appears once.
- [ ] Two different passages of the same publication retain distinct citation handles.
- [ ] Tied scores yield repeatable pages for the same candidates.
- [ ] A disabled document or base contributes no lexical or vector candidates.
- [ ] A simulated provider outage yields labeled keyword results and one tool execution record.
- [ ] A canceled search cannot deliver results from a late branch.
- [ ] Deterministic fixtures compare vector-only and hybrid results for identifiers and paraphrases.

## Open Questions

None

## References

- [Knowledge Retrieval & Agent Integration](017-001-knowledge-retrieval.md)
