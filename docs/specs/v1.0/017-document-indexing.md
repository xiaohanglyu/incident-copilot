# 017 - Document Indexing

## Background

A project can publish new runbooks while an investigation is in progress. Indexing must preserve source locations and keep outdated material out of new searches.

## Goal

Build a searchable index of eligible project publications without blocking publication or requiring an embedding provider for document management.

## Non-Goals

- Agent tools, relevance ranking, parent-child indexes, and LLM-based chunking.
- Per-project model selection, live configuration editing, and a standalone vector database.

## Requirements

### Functional Requirements

- Extend the read-only Model Registry with CHAT and EMBEDDING capabilities. Default existing models to CHAT and exclude embedding-only models from chat selection.
- Support OpenAI and Ollama embedding providers. Select one embedding model across projects through backend configuration at startup.
- Show admins the provider, model ID, input limit, vector dimension, availability, and whether processing is external.
- Let admins and project owners prohibit external embeddings per project. Apply the restriction to document batches and queries, including queued work.
- Show the current publication's indexing state, last attempt, and safe failure reason separately from file processing in Document Details.
- Queue indexing asynchronously after publication, including rollback. Process uploaded and manually authored documents through the same workflow.
- Let managers retry failed indexing. Let admins rebuild incompatible indexes by project.

### Non-Functional Requirements

- Recheck project, publication, and provider eligibility before each external request and before activating results.
- Keep credentials, text, and vectors out of logs and error responses.
- Make repeated delivery and worker restarts safe. Expose only complete vector sets for a publication.
- Keep chat, manual publication, and human keyword search available during provider outages.

## Constraints

- Only the current publication of a live document with AI Retrieval enabled on both document and base in an active project is eligible.
- Exclude stale or ineligible entries immediately, even before cleanup. Preserve source publications and existing citations.
- Never compare embeddings from different model configurations, even at equal dimensions.
- The external embedding setting governs embedding requests only. Chat provider selection remains separate.

## Proposed Design

### Chunking

| Input | Preferred boundaries |
| --- | --- |
| Markdown | Heading hierarchy, paragraphs, fenced code, and tables |
| TXT | Paragraphs and sentences |
| PDF | Available headings and paragraphs with page references when available |
| DOCX | Heading styles, paragraphs, and tables when preserved by extraction |

- Use structural boundaries first. Recursively split oversized sections by paragraph, sentence, then token span. Fall back to text boundaries when structure is missing.
- Configure a 512-token target, 64-token overlap within a split section, 100-token minimum target, and 768-token maximum. Merge short neighbors within a section when they fit.
- Count the title and section path in the embedding input limit. Respect the smaller of the configured maximum and the model limit.
- Keep code and tables intact when possible. Split long code by line and long tables by row. Repeat language markers or column headers in embedding input.
- Store original excerpts separately from added context. Keep stable text offsets within the immutable publication even when page information is unavailable.

### Storage and lifecycle

```mermaid
flowchart TD
    A[Prepare chunks and source ranges] --> B{Embeddings allowed and configured?}
    B -->|No| C[Keyword search only]
    B -->|Yes| D[Recheck eligibility]
    D -->|Eligible| E[Embed and validate a batch]
    D -->|Revoked| F[Discard staged output]
    E -->|More batches| D
    E -->|Failure| G[Keep failed generation inactive]
    E -->|Last batch verified| H{Still current and eligible?}
    H -->|No| F
    H -->|Yes| I[Activate complete generation]
```

Use PostgreSQL with pgvector and an HNSW cosine index using default parameters. Validate the configured dimension against the model output and index before accepting vectors.

| Record | Stored information |
| --- | --- |
| document_index | Project, document version, generation, chunking configuration, provider and model identity, model revision when available, dimension, state, attempts, timestamps, safe failure |
| document_chunk | Index generation, ordinal, original text, heading path, source range, optional pages, and embedding when available |

Preserve project-scoped references. Enforce unique chunk ordinals per generation. Stage batches under a new generation and activate them atomically.

| Event | Effect |
| --- | --- |
| Eligible publication | Queue PENDING work. The worker claims it as PROCESSING and prepares text before embedding in batches. |
| All vectors verified | Mark READY and activate only if the publication and configuration are still current. |
| Provider absent or prohibited | Keep text searchable in KEYWORD_ONLY mode. Send no embedding request. |
| Provider or worker failure | Mark FAILED after a failed attempt. Keep published text available for keyword fallback. |
| Model, dimension, or chunking policy changes | Mark incompatible generations STALE. Require an admin rebuild before vector use. |
| Move, disable, delete, or policy change | Reevaluate eligibility immediately. On renewed eligibility, reuse only a complete compatible generation or queue missing work. |

### Management API

Prefix routes with `/api/v1/projects/{projectId}`. Use JSON and return `ApiError` on failure.

| Method and path | Access | Result |
| --- | --- | --- |
| PATCH /knowledge-settings | Admin or project owner | Save allowExternalEmbeddings for the project. |
| GET /documents/{documentId}/index | Admin or project owner | Current publication, indexing state, chunk count, and latest attempt |
| POST /documents/{documentId}/index/retry | Admin or project owner | 202 with the queued or already pending job |
| POST /knowledge-index/rebuild | Admin | 202 with a rebuild identifier for eligible publications |

## Failure Handling

| Scenario | Expected Behavior |
| --- | --- |
| Invalid chunk limits or overlap prevents forward progress | Reject the indexing configuration with a clear diagnostic. |
| Wrong vector count, dimension mismatch, or unsupported index dimension | Reject the generation and identify the configuration issue. |
| Worker finishes after replacement, deletion, or loss of access | Discard stale output without activating it. |
| Requested resource belongs to another project | Return 404 without job or document details. |

## Acceptance Criteria

- [ ] The chat selector excludes embedding-only models while admins can inspect their availability.
- [ ] A draft edit creates no indexing job. Publishing it queues one logical job for the new version.
- [ ] Each supported format yields ordered excerpts that resolve to the original text.
- [ ] An oversized code block and table split within the model limit while retaining their context.
- [ ] A project prohibiting external embeddings sends no content to a configured external provider.
- [ ] A failed second batch exposes no partial vector set. Retrying produces one complete generation.
- [ ] Changing models at equal dimensions excludes old vectors until a successful rebuild.
- [ ] Moving a document to an excluded base prevents an in-flight worker from activating its index.
- [ ] With no embedding credentials, a published document remains available to keyword search.
- [ ] Integration tests exercise cosine search against a real pgvector index using deterministic test vectors.

## Open Questions

- [ ] Should new projects permit external embeddings by default or require an explicit opt-in?

## References

- [Model Registry](006-model-registry.md)
- [Knowledge Base & Document Management](016-knowledge-base-and-document-management.md)
- [pgvector](https://github.com/pgvector/pgvector)
