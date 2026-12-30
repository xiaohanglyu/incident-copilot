# 016-001 - Document Upload & Processing

## Background

Project teams have existing manuals and runbooks in several formats. A failed replacement must leave the published file available.

## Goal

Let admins and project owners upload, inspect, and publish files while preserving each original alongside its extracted text.

## Non-Goals

- URL imports, external synchronization, OCR, spreadsheets, slides, and full Word layout reproduction.
- Online editing of extracted text, automatic publication, and scheduled deletion of originals.

## Requirements

### Functional Requirements

- Offer drag-and-drop and multi-select in New Document → Upload Files. Accept up to 10 files per batch and 20 MB per file.
- Show progress, processing state, and failures independently for each file.
- Default the title to the filename and type to General. Allow metadata edits before publication.
- On a title conflict, offer rename or explicit replacement of an existing uploaded document.
- Warn on an identical SHA-256 digest within the same knowledge base. A duplicate alone does not block upload.
- Allow Upload New Version to change the file format while retaining the document's source.
- Require a manager to publish a successfully processed draft explicitly.
- Offer original downloads from the draft and each published version according to access.

| Format | Extracted text | Preview |
| --- | --- | --- |
| Markdown (.md) | Preserve Markdown | Sanitized rendered Markdown |
| Plain text (.txt) | Preserve plain text | Plain text |
| PDF (.pdf) | Extract the text layer | Browser PDF viewer |
| Word (.docx) | Extract readable text | Extracted text |

Preserve headings, paragraphs, and table structure where extraction supports them.

### Non-Functional Requirements

- Keep originals private in S3-compatible object storage, including local development.
- Validate actual content and size on the backend. Bound extraction resources and prevent external resource fetches.
- Process asynchronously using a PostgreSQL job queue and a backend worker.
- Recheck access before issuing any file transfer authorization. Scope it to one object and operation.

## Constraints

| Action | Admin | Project Owner | On-call Engineer | Stakeholder |
| --- | --- | --- | --- | --- |
| Upload, replace, retry, inspect draft files, publish | All projects | Own projects | No | No |
| Preview or download published versions | All projects | Own projects | Assigned projects | No |

- Apply the disabled-project and project isolation rules to every transfer.
- Never expose unpublished files through publication links.
- Retain original files on soft deletion. Allow historical access only through authorized existing citations.

## Proposed Design

```mermaid
sequenceDiagram
    actor Owner as Manager
    participant API as Backend
    participant Store as Object storage
    participant DB as PostgreSQL
    participant Worker
    Owner->>API: Request an upload target
    API-->>Owner: Scoped upload URL
    Owner->>Store: Transfer original file
    Owner->>API: Complete this upload
    API->>Store: Verify and seal the object
    API->>DB: Save draft file and queue job
    API-->>Owner: Return job ID
    Worker->>DB: Claim job
    Worker->>Store: Read original
    Worker->>Worker: Extract text
    Worker->>DB: Check lease and current draft file
    alt Current claim and file
        Worker->>DB: Save extracted text or failure reason
    else Replaced file, deleted document, or expired claim
        Worker->>Worker: Discard late result
    end
```

Store the immutable object key, original filename, media type, size, digest, and extracted PostgreSQL TEXT on the draft and corresponding publication.
Verify the digest against stored bytes. Seal each accepted object against further writes from the upload URL. A replacement uses a fresh key. Rollback references the original version's file and text.

| Entity | Stored information |
| --- | --- |
| document_processing_job | Project, document, source object key, processing state, attempt, worker lease, timestamps, and safe failure reason |

| Transition | Trigger and result |
| --- | --- |
| Accepted → PENDING | Verify the stored file and enqueue work. Return without waiting for extraction. |
| PENDING → PROCESSING | A worker claims the job exclusively. |
| PROCESSING → READY | Persist text only if the same file is still current. Enable publication. |
| PROCESSING → FAILED | Retain the original and show a safe failure reason. |
| FAILED → PENDING | A manager retries the same original without uploading it again. |

Use JSON for the application API under `/api/v1/projects/{projectId}`.
Transfer bytes separately through short-lived, scoped object storage URLs. Return failures as `ApiError`.

| Method | Path | Contract |
| --- | --- | --- |
| POST | /document-uploads | Validate batch metadata and issue a temporary upload target per accepted file. |
| POST | /document-uploads/{uploadId}/complete | Verify one transfer and create or replace a draft. Return job ID, state, and duplicate warning if applicable. |
| GET | /documents/{documentId}/processing-jobs/{jobId} | Return current state and any safe failure reason. |
| POST | /documents/{documentId}/processing-jobs/{jobId}/retry | Requeue a failed job for the current draft file. |
| POST | /documents/{documentId}/draft/file-access | Authorize preview or download of the current draft file. |
| POST | /documents/{documentId}/versions/{versionId}/file-access | Authorize preview or download of the exact published file. |

## Failure Handling

| Scenario | Expected Behavior |
| --- | --- |
| Batch exceeds 10 files | Reject before issuing upload targets. |
| Unsupported, oversized, or mismatched file | Reject that file and continue the remaining uploads. |
| Transfer interrupted or storage unavailable | Keep the existing document intact. Do not queue extraction for incomplete bytes. |
| Image-only PDF, unreadable file, or extraction timeout | Mark the job FAILED and block publication. |
| Worker stops unexpectedly | Reclaim expired work. Ignore results from an expired claim. |
| File replaced or document deleted during processing | Discard late results without recreating or overwriting a draft. |

## Acceptance Criteria

- [ ] A batch of 10 files is accepted and a batch of 11 is rejected.
- [ ] A valid 20 MB file succeeds while a larger file in the same batch is rejected.
- [ ] Each supported format produces its specified preview and downloadable original.
- [ ] A duplicate with a distinct title produces a warning and can still be published.
- [ ] Uploading a replacement cannot convert a manually created document into a file upload.
- [ ] An image-only PDF fails without blocking another file in the batch.
- [ ] Retrying after a transient processing failure produces a ready draft without a second upload.
- [ ] A ready replacement remains private until publication.
- [ ] After replacing a PDF with a DOCX, downloading the first version returns the original PDF bytes.
- [ ] A late worker cannot replace the text of a newer file.
- [ ] An on-call engineer cannot request a draft transfer or a file from another project.

## Open Questions

None

## References

- [Knowledge Base & Document Management](016-knowledge-base-and-document-management.md)
