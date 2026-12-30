# v1.0 - Incident Copilot MVP

## Goal

Help on-call engineers manage incidents with or without AI, verify recovery in the Fault Lab, and publish evidence-based postmortems.

## Features

Each main ID covers one capability. Phase order determines delivery order. Use a numbered sub-spec for changes to a completed feature.
Keep each change small enough to review with its tests in one pull request.

**Lifecycle ownership**

| Scope | Spec | Lifecycle |
|---|---|---|
| Incident | [008](008-incident-management.md#constraints) | `OPEN` → `INVESTIGATING` → `RESOLVED` → `CLOSED`. Reopen returns a resolved incident to `INVESTIGATING`. Cancel moves `OPEN` or `INVESTIGATING` to `CANCELLED`. |
| Investigation session | [009](009-investigation-chat.md), [010](010-investigation-session-management.md) | An incident can have zero or more sessions. Session access follows incident permissions and status without a separate state machine. |
| Remediation action | 028 | Each proposed action starts as `PENDING`. It moves to `REJECTED` or `APPROVED`. An approved action enters `EXECUTING` and ends as `SUCCEEDED` or `FAILED`. |

**Managed resource lifecycle**

MCP templates, connections, tools, knowledge bases, documents, and global and project skills use `enabled` and `deleted_at`.
A deletion timestamp takes precedence over the enabled flag. Enabling or disabling never creates a content version.

| State | Effect |
| --- | --- |
| ENABLED | Available subject to current permissions, publication, connection, and readiness checks. |
| DISABLED | Editable but excluded from new use. Human document access and existing template or global skill pins remain valid. |
| DELETED | Soft-deleted and hidden from ordinary use. Preserve history and existing authorized references. |

**Platform and Access Management**

| ID | Feature | Status |
| -- | ------- | ------ |
| 001 | [Backend Foundation](001-backend-foundation.md) — Set up Spring Boot, migrations, health checks, and API errors. | Done |
| 001-001 | [Monorepo Restructure](001-001-monorepo-restructure.md) | Done |
| 001-002 | [Backend Package Structure](001-002-backend-package-structure.md) | Done |
| 001-003 | [PostgreSQL 18 and UUID v7](001-003-postgresql-18-and-uuid-v7.md) | Done |
| 001-004 | [Singular Database Table Names](001-004-singular-database-table-names.md) | Done |
| 001-005 | [Consolidate Flyway Migrations](001-005-consolidate-flyway-migrations.md) | Done |
| 002 | [Authentication](002-authentication.md) — Support OIDC sign-in, first-login provisioning, shared sessions, and sign-out. | Done |
| 002-001 | [Authentication Postman Tests](002-001-authentication-postman.md) | Done |
| 002-002 | [Configurable OIDC Provider](002-002-configurable-oidc-provider.md) | Done |
| 002-003 | [Frontend Authentication Pages](002-003-frontend-authentication-pages.md) | Done |
| 003 | [Access Management](003-access-management.md) — Manage users, projects, memberships, and scoped roles. | Done |
| 003-001 | [Add Project Members by Email or UUID](003-001-add-project-members.md) | Done |
| 004 | [Frontend Foundation](004-frontend-foundation.md) — Provide a responsive shell, routing, and a shared API client. | Done |
| 005 | [Access Management UI](005-access-management-ui.md) — Handle session expiry, project switching, and user and membership management. | Done |
| 005-001 | [Full-stack Integration Tests for Access Management](005-001-full-stack-integration-tests.md) | Done |

**Phase 1 — Model Foundation**

| ID | Feature | Status |
| -- | ------- | ------ |
| 006 | [Model Registry](006-model-registry.md) — Inspect configured providers, model availability, token limits, and tokenizers. | Done |
| 006-001 | [Provider Connection Test](006-001-provider-connection-test.md) | Done |
| 007 | [Model Invocation + Project Chat](007-model-invocation-and-project-chat.md) — Send one prompt to a selected model without history or project data. | Done |

**Phase 2 — Incident & Conversation**

| ID | Feature | Status |
| -- | ------- | ------ |
| 008 | [Incident Management](008-incident-management.md) — Report and find incidents, manage status from the workspace header, and review the event history. | Done |
| 009 | [Investigation Chat](009-investigation-chat.md) — Select a model, receive complete replies, and resume a saved multi-turn conversation. | Done |
| 009-001 | [Investigation Streaming](009-001-investigation-streaming.md) — Stream replies, stop generation, and preserve incomplete answers. | Done |
| 009-002 | [Investigation Reply Rendering](009-002-investigation-reply-rendering.md) — Render Markdown, code, tables, and math in streamed and saved assistant replies. | Done |
| 010 | [Investigation Session Management](010-investigation-session-management.md) — Create, list, rename, and switch chats with independent model selections. | Done |

**Phase 3 — Agent Core**

| ID | Feature | Status |
| -- | ------- | ------ |
| 011 | [Context Management](011-context-management.md) — Combine global instructions, current incident details, completed turns from this session, and the current prompt. | Done |
| 012 | [Tool Registry](012-tool-registry.md) — Register three general and three incident tools and control access to the global and project catalogs. | Done |
| 013 | [Tool Execution](013-tool-execution.md) — Test six read-only tools in an investigation session and record each execution outcome. | Done |
| 014 | [Agent Loop](014-agent-loop.md) — Choose tools, evaluate results, and stop on completion, interruption, or limits. | Draft |
| 015 | [MCP Management](015-mcp-management.md) — Manage global templates and independent project connections, starting with hosted GitHub. | Draft |
| 015-001 | [MCP Tool Integration](015-001-mcp-tool-integration.md) — Discover read-only tools and verify the agent loop against hosted GitHub. | Draft |

**Phase 4 — Knowledge Management**

| ID | Feature | Status |
| -- | ------- | ------ |
| 016 | [Knowledge Base & Document Management](016-knowledge-base-and-document-management.md) — Manage project knowledge bases, Markdown drafts, and immutable publications. | Draft |
| 016-001 | [Document Upload & Processing](016-001-document-upload-and-processing.md) — Preserve original files and extract text asynchronously for review before publication. | Draft |
| 016-002 | [Document Search & Discovery](016-002-document-search-and-discovery.md) — Browse and filter authorized project documents using PostgreSQL keyword search. | Draft |
| 017 | [Document Indexing](017-document-indexing.md) — Chunk eligible publications and build versioned pgvector indexes with project embedding controls. | Draft |
| 017-001 | [Knowledge Retrieval & Agent Integration](017-001-knowledge-retrieval.md) — Search on demand, resolve @ mentions, and cite exact publications in Investigation Chat. | Draft |
| 017-002 | [Hybrid Search](017-002-hybrid-search.md) — Combine literal and semantic matches with reciprocal rank fusion. | Draft |
| 018 | [Skill Management](018-skill-management.md) — Compose project instructions from pinned global skill versions and exchange SKILL.md files. | Draft |
| 018-001 | [Skill Discovery & Agent Integration](018-001-skill-discovery-and-agent-integration.md) — Load skills on demand or by $ selection and record the versions used per Send. | Draft |

**Phase 5 — Fault Lab & Root Cause Investigation**

| ID | Feature | Status |
| -- | ------- | ------ |
| 019 | Fault Lab Foundation — Run isolated services and dependencies in a resettable local kind cluster. | Draft |
| 020 | Failure Scenarios — Reproduce failures with known causes, expected evidence, and independent recovery criteria. | Draft |
| 021 | Observability Tools — Query Fault Lab metrics, logs, and traces through Grafana with Prometheus, Loki, and Tempo. | Draft |
| 021-001 | Self-hosted MCP Integrations — Verify read-only Kubernetes, PostgreSQL, and Grafana tools against the Fault Lab. | Draft |
| 022 | Evidence Management — Keep evidence and link findings to their sources. | Draft |
| 023 | Root Cause Analysis & Investigation Evaluation — Use the existing agent loop to test competing hypotheses, cite evidence, and report uncertainty. Evaluate completed investigations against hidden Fault Lab scenarios. | Draft |

**Phase 6 — Advanced Investigation**

| ID | Feature | Status |
| -- | ------- | ------ |
| 024 | Incident Memory — Let the investigator save, confirm, correct, and invalidate findings with source references for reuse across sessions. | Draft |
| 025 | Memory Extraction — Suggest findings from new turns and linked evidence for investigator review. Flag duplicates and conflicting claims. | Draft |
| 026 | Investigation Timeline — Show progress from incident events, investigation steps, and decisions in chronological order. | Draft |
| 027 | Impact Assessment — Identify affected services, users, and business functions from evidence. | Draft |

**Phase 7 — Remediation**

| ID | Feature | Status |
| -- | ------- | ------ |
| 028 | Remediation Proposal — Define the action lifecycle and capture the rationale, evidence, risks, expected result, rollback, and verification steps. | Draft |
| 029 | Action Approval — Let only the assigned investigator approve or reject each pending action. | Draft |
| 030 | Action Execution — Execute approved actions in the Fault Lab and record each outcome independently. | Draft |
| 031 | Recovery Verification — Compare fresh evidence with the scenario's recovery criteria. | Draft |

**Cancellation after execution (late MVP)**

Phase 7 extends the initial cancellation rule in 008 once action execution and recovery verification are available.

- Block cancellation while an action is running or its effects are unknown.
- For each change, including partial changes after a failure, verify rollback or record the assigned investigator’s decision to keep it.
- Allow cancellation when all changes are accounted for, including when execution made no changes.

**Phase 8 — Reporting**

| ID | Feature | Status |
| -- | ------- | ------ |
| 032 | Investigation Report — Generate findings with supporting evidence. | Draft |
| 033 | Stakeholder View — Show shared incident summaries, published updates, and authorized reports. | Draft |
| 034 | Postmortem — Draft a postmortem on resolution and support editing, review, and publication. | Draft |

**Phase 9 — Administration**

| ID | Feature | Status |
| -- | ------- | ------ |
| 035 | System Configuration — Manage external integrations and operational limits. | Draft |
| 036 | Model Observability — Trace each call with its status, latency, token usage, and errors. | Draft |
| 037 | Usage & Cost — Review aggregate model usage and estimated costs and manage quotas. | Draft |
| 038 | Audit Logging — Search sensitive operations, approvals, and administrative changes. | Draft |

**Phase 10 — Final Project Optimization**

| ID | Feature | Status |
| -- | ------- | ------ |
| 039 | [MCP OAuth 2.0 Authentication](039-mcp-oauth-authentication.md) — Support project-level Client Credentials and Authorization Code with PKCE per connection. | Draft |
| 040 | Token Budget — Count input with the selected tokenizer and fit the assembled context within the space left after reserving output tokens and a safety margin. | Draft |
| 041 | Context Compaction — Summarize older turns within each session while preserving facts, decisions, and references. | Draft |
| 042 | Large Content Processing — Split, filter, and summarize large tool results without losing source references. | Draft |
| 043 | Ticket Integration — Review and correct incident details retrieved by ticket ID. | Draft |
| 044 | Reranking — Compare model-based reordering of retrieved passages against the baseline using Fault Lab investigation results. | Draft |

## Out of Scope

- Multi-agent orchestration and a separate root cause analysis agent.
- General restoration of deleted resources. Reconsider a recycle bin during final optimization. MCP tools can be explicitly re-added through discovery.
- Scheduled MCP health and security checks, automatic reconnection, and circuit breakers. Revisit these as needed.
- Executing remediation actions outside the Fault Lab.
- Automatically approving remediation actions.
- Changing incident status in response to model output, execution results, or recovery checks.
- Transferring incidents between projects or reassigning investigators.
- Allowing multiple investigators to direct the same investigation.

## Release Criteria

**Access and navigation**

- [ ] The application shell works on phones and desktops without a running backend.
- [ ] A new user can sign in through Keycloak without receiving a business role.
- [ ] A user with multiple roles retains the scope of each grant.
- [ ] Switching projects shows only actions allowed by global and current project roles.
- [ ] The backend rejects unauthorized requests made directly to the API.
- [ ] Users cannot change their own roles or account status.
- [ ] Every active project retains at least one active owner.
- [ ] Project owners can manage members, documents, and skills in their projects.
- [ ] Project owners cannot grant global roles.
- [ ] Project owners can review their projects' investigation history and raw evidence.

**Models and conversations**

- [ ] Only admins can inspect model configuration.
- [ ] Any active project member, including a stakeholder, can send a custom prompt in Project Chat.
- [ ] Project Chat supports complete and streamed replies.
- [ ] A user can stop generation before the reply finishes.
- [ ] A timed-out request leaves the user able to send another prompt.
- [ ] The backend rejects oversized requests before contacting the provider.
- [ ] An investigator can continue a long conversation after older turns are summarized.

**Incident management**

- [ ] An engineer can create an incident from a manual description.
- [ ] An engineer can start from a ticket and correct the imported details.
- [ ] A failed ticket lookup explains the failure and offers manual entry.
- [ ] The incident creator remains the sole investigator throughout the incident.
- [ ] An authorized user can manage the incident from the header without using AI.
- [ ] The timeline identifies who changed each incident status and when.
- [ ] Reopening a resolved incident requires a reason and preserves its history.
- [ ] Closure requires a postmortem review for the current resolution.
- [ ] Before remediation starts, an authorized user can cancel a false alarm with a reason and no postmortem.
- [ ] Closed and cancelled incidents cannot change status.

**Investigation sessions and progress**

- [ ] Only the assigned investigator can direct an investigation.
- [ ] Only the assigned investigator can create sessions, switch models, or send messages.
- [ ] An incident stays `OPEN` until manual start, the first accepted prompt, or cancellation.
- [ ] First Send from `OPEN` creates the default chat and starts the investigation in one transaction.
- [ ] Follow-up prompts include earlier completed turns from that chat.
- [ ] Stopping a stream preserves partial text after reload.
- [ ] Renaming a chat preserves its history.
- [ ] New Chat starts a separate conversation under the same incident.
- [ ] A model request excludes messages and summaries from other sessions.
- [ ] Switching models preserves the current session’s messages.
- [ ] Changing one session’s model leaves other sessions’ selections unchanged.
- [ ] Earlier model calls retain the model IDs used at the time of each call.
- [ ] After a restart, the investigator can resume each session with its saved model selection.
- [ ] Authorized readers have read-only access to existing conversations after resolution, closure, or cancellation.
- [ ] Reopening lets the investigator resume any previous session.
- [ ] The timeline can show repeated remediation attempts while the incident remains `INVESTIGATING`.
- [ ] The investigator can redirect the agent or stop its current activity.
- [ ] Before full token budgeting is available, the agent limits retrieved excerpts and tool output to fit the request and discloses truncation.
- [ ] The agent uses relevant project documents and skills within the caller's permissions.
- [ ] The agent correlates evidence from multiple sources to assess impact.
- [ ] The workspace distinguishes observations, hypotheses, and confirmed findings.
- [ ] The agent identifies missing evidence and suggests the next check when the cause is uncertain.
- [ ] The investigator can confirm or reject a proposed cause.

**Project knowledge**

- [ ] A project owner can publish a Markdown document and prepare a revision without exposing draft edits to readers.
- [ ] An uploaded document can be reviewed, published, and found by a phrase in its extracted text.
- [ ] An investigator can follow an existing citation to its authorized version after a newer publication.
- [ ] Disabling a base or document excludes the affected publications from AI retrieval while preserving human search.
- [ ] An investigator can select a project skill with $ or let the agent select one from its description.
- [ ] A saved investigation identifies the exact skill versions used without carrying their bodies into another Send.
- [ ] An investigator can retrieve a runbook by an exact error identifier or a paraphrased symptom and verify its cited passage.
- [ ] A project that blocks external embeddings can use keyword retrieval without sending documents or queries to the external embedding provider.

**Incident Memory**

- [ ] A new chat can use the current incident description without asking the investigator to repeat it.
- [ ] The investigator can save a finding from a message without changing the original report.
- [ ] Each memory links to its source and preserves the observation time when known.
- [ ] Another session on the same incident can use a confirmed finding without receiving the source conversation.
- [ ] Memory retrieval respects the caller's access to the underlying sources.
- [ ] A session never receives memories from a different incident.
- [ ] Only the assigned investigator can confirm, correct, or invalidate a memory.
- [ ] Corrections preserve the original entry and link to it.
- [ ] Superseded and invalidated entries are excluded from subsequent memory retrieval.
- [ ] Summarizing a session does not change shared memories.
- [ ] AI suggestions remain outside shared model context until confirmed.
- [ ] Reprocessing the same turns does not create duplicate suggestions.
- [ ] Conflicting suggestions leave confirmed findings unchanged pending review.
- [ ] An extraction failure does not interrupt chat.

**MCP integrations**

- [ ] A project owner can connect to hosted GitHub without deploying an MCP server or running the Fault Lab.
- [ ] An investigator can ask about recent changes and verify the answer against GitHub commits and pull requests.
- [ ] An investigator can query cluster state, database health, and monitoring data through the Fault Lab MCP servers.

**Root cause analysis and investigation evaluation (023)**

- [ ] An investigator can reproduce a known failure and investigate it using the same agent loop, project knowledge, skills, and tools available in a regular investigation.
- [ ] The scenario's answer key and expected evidence are inaccessible to the agent through prompts, retrieval, and tools.
- [ ] The investigation result identifies the suspected cause, supporting sources, competing explanations, and remaining uncertainty.
- [ ] After the investigation ends, evaluation compares the reported cause and cited evidence with the scenario's answer key.
- [ ] A correct guess without supporting evidence does not count as a successful investigation.
- [ ] Each run records the scenario, outcome, evidence coverage, tool call count, duration, and token usage when available.
- [ ] Repeated runs report root cause accuracy and investigation success rate separately.

**Fault Lab and recovery**

- [ ] An admin can reset the Fault Lab and replay the same failure.
- [ ] The agent stops when it reaches a configured execution limit.
- [ ] An admin cannot approve a change on another investigator's behalf.
- [ ] Rejected or unapproved changes never execute.
- [ ] Cancellation fails while an action is running or its effects are unknown.
- [ ] Each applied change requires verified rollback or explicit acceptance by the assigned investigator before cancellation.
- [ ] No remediation action can start after cancellation.
- [ ] The workspace distinguishes proposed actions, execution results, and recovery checks.
- [ ] A successful action with failing recovery checks leaves the incident unresolved.
- [ ] Passing recovery checks leaves the incident in `INVESTIGATING` until a user confirms resolution.
- [ ] An authorized person can confirm resolution without executing a proposed fix.

**Reporting and administration**

- [ ] A stakeholder needs an explicit grant to view an incident.
- [ ] Stakeholders cannot read internal conversations, raw evidence, or tool execution details.
- [ ] A report links each finding to its supporting evidence.
- [ ] Resolution produces a draft postmortem for the investigator to review and edit.
- [ ] Authorized readers can view the published postmortem.
- [ ] Admins can inspect individual model calls and their traces.
- [ ] Admins can configure integrations, operational limits, and quotas.
- [ ] Admins can review aggregate usage and estimated costs.
- [ ] Each sensitive operation records an audit event from its first release.

## Open Questions

**Possible future features**

- [ ] Should admins be able to set a temperature for each model that supports it?
- [ ] Should project owners be able to customize the investigation system prompt by adding project-specific instructions to the global prompt?

**Product**

- [ ] Should project owners be able to publish postmortems created by other engineers?
- [ ] Should investigation reports require explicit publication before stakeholder access?
- [ ] How should incident severity be classified?

**AI Investigation**

- [ ] What evidence is sufficient to confirm a root cause?
- [ ] How should competing hypotheses be ranked?
- [ ] When should new investigation turns trigger memory extraction?
- [ ] How should confirmed memories be ranked when the token budget is limited?
- [ ] How should long investigation conversations be summarized?
- [ ] What limits should apply to investigation time, tool calls, and model usage?

**Integrations**

- [ ] Which model provider should be supported initially?
- [ ] Should the initial ticket integration use a real provider or a simulated ticket service?

**Data and Security**

- [ ] How should sensitive details be filtered before findings are shared across sessions?
- [ ] How long should investigation records be retained?
- [ ] Should evidence be stored as snapshots, references, or both?
- [ ] Which information must be redacted before model submission?
- [ ] How should sensitive evidence be excluded from published reports?
