# v1.0 — Incident Copilot MVP

## 1. Overview

Incident Copilot is an AI-assisted incident investigation platform that helps engineers investigate service failures, identify potential root causes, evaluate remediation options, and document incidents.

The platform provides a web-based investigation workspace where engineers can interact with an AI agent, inspect evidence, guide investigations, and approve actions.

Project owners maintain project knowledge and investigation skills. Stakeholders can monitor incident status and access authorized reports without interrupting the investigating engineer.

A dedicated Fault Lab provides a controlled environment for simulating real-world incidents, evaluating investigation quality, and verifying remediation outcomes.

## 2. Goals

The primary goal of v1.0 is to deliver a working end-to-end incident investigation workflow, from incident creation to postmortem generation.

The MVP should demonstrate that the platform can:

- Help engineers investigate incidents with less manual effort.
- Collect and correlate evidence from multiple data sources.
- Identify potential root causes supported by evidence.
- Allow engineers to guide investigations and control remediation actions.
- Preserve investigation history and decisions.
- Provide stakeholders with visibility into incident status.
- Generate structured postmortems from investigation records.
- Validate investigation and remediation capabilities through reproducible failure scenarios.

## 3. System Scope

The MVP consists of three main components.

| Component | Responsibility |
|---|---|
| Frontend | Provides role-based interfaces for investigation, incident monitoring, knowledge management, and administration. |
| Backend | Handles authentication, authorization, incident management, AI investigation, tool execution, persistence, and reporting. |
| Fault Lab | Simulates service failures and provides a controlled environment for investigation and recovery verification. |

### 3.1 Frontend

The frontend provides a web application with role-based navigation, views, and actions.

Users should be able to:

- Sign in and sign out.
- View resources and actions available to their role.
- View incidents within their authorized scope.
- Create and investigate incidents.
- Interact with the AI agent through a conversational interface.
- Inspect evidence, findings, and tool execution results.
- Review and approve proposed remediation actions.
- Manage project documents and skills.
- Monitor incident progress.
- Review investigation reports and postmortems.

The interface should clearly distinguish between:

- Observed facts.
- AI-generated hypotheses.
- Confirmed findings.
- Proposed actions.
- Executed actions.
- Recovery verification results.

### 3.2 Backend

The backend provides APIs and application services required by the frontend and investigation agent.

Its responsibilities include:

- Authentication and authorization.
- User, role, and project management.
- Incident lifecycle management.
- Investigation session management.
- Conversation history persistence.
- AI agent orchestration.
- Knowledge and skill management.
- Tool and MCP integration.
- Evidence collection and storage.
- Action approval and execution.
- Incident timeline and audit logging.
- Investigation report generation.
- Postmortem generation and publication.
- Integration with the Fault Lab.

The backend must enforce authorization and operational restrictions independently of the frontend and AI model.

### 3.3 Fault Lab

The Fault Lab provides a reproducible environment for evaluating Incident Copilot against simulated production incidents.

It should support:

- Simulated services and dependencies.
- Controlled failure injection.
- Observable logs, metrics, and service behavior.
- Known root causes and expected outcomes.
- Remediation execution.
- Recovery verification.
- Environment reset and scenario replay.

The Fault Lab is isolated from production environments.

## 4. User Roles and Permissions

The MVP supports four predefined roles.

Authentication (002) establishes the current user's identity. New users have no business role by default. [Access Management (003)](003-access-management.md) defines one global role (Admin) and three project roles. A user can hold multiple roles, with different assignments in each project. Nobody may change their own roles or account status.

### 4.1 On-call Engineer

The primary user responsible for investigating and resolving incidents.

An on-call engineer can:

- View assigned projects and authorized incidents.
- Create incidents using a manual description or ticket ID.
- Start an AI-assisted investigation.
- Provide additional context during an investigation.
- Guide the direction of an investigation.
- Review collected evidence and proposed root causes.
- Request further investigation.
- Approve or reject proposed actions within their permissions.
- Verify remediation outcomes.
- Update the status of assigned incidents.
- Resolve assigned incidents.
- Generate, review, and edit postmortems.
- Resume previous investigations.

For v1.0, the engineer who creates an incident is responsible for its investigation throughout its lifecycle.

### 4.2 Project Owner

A project can have multiple owners with equal permissions. Each active project needs at least one active owner.

A project owner can:

- Access incidents in projects they own.
- View members and assign or remove project roles, including Project Owner, only in those projects.
- View investigation history and evidence.
- Manage project information and metadata.
- Create, update, and remove project documentation.
- Create, update, enable, and disable investigation skills.
- Manage incident information and status within their projects.
- Manage stakeholder access to incidents.
- Review investigation reports and postmortems.
- Perform on-call engineer responsibilities for incidents they initiate.

Project owners cannot modify global accounts or configuration, grant Admin, or manage other projects.

### 4.3 Admin

An administrator manages the platform and its global configuration.

An admin can:

- Manage users and role assignments.
- Create projects and manage their status, owners, and members.
- Manage resource access permissions.
- Manage system-wide documents and skills.
- Inspect model providers and configure external integrations.
- Configure available tools and MCP servers.
- Manage system-wide operational policies.
- Access incidents, investigation records, and audit logs.
- Manage Fault Lab scenarios and environments.
- Perform project owner and on-call engineer responsibilities for incidents they initiate.

Administrative privileges do not bypass action approval requirements.

### 4.4 Stakeholder

A stakeholder is a read-only user who needs visibility into specific incidents.

A stakeholder can:

- Ask questions in Project Chat (007).
- View explicitly authorized incidents.
- View incident status and impact summaries.
- View published incident updates.
- View authorized investigation reports.
- View published postmortems.

A stakeholder cannot:

- Create or modify incidents.
- Participate in investigations.
- Send messages in Investigation Chat or direct the investigation agent.
- Access internal investigation conversations.
- Access raw logs or tool execution details.
- Approve or execute actions.
- Manage documents, skills, or system configuration.

### 4.5 Permission Matrix

| Capability | On-call Engineer | Project Owner | Admin | Stakeholder |
|---|:---:|:---:|:---:|:---:|
| Use Project Chat | Project | Project | All | Project |
| View authorized incidents | ✓ | ✓ | ✓ | ✓ |
| View incident status | ✓ | ✓ | ✓ | ✓ |
| Create incidents | ✓ | ✓ | ✓ | — |
| Start investigations | Own | Own | Own | — |
| Continue own investigations | ✓ | ✓ | ✓ | — |
| View investigation history | Own | Project | All | — |
| View raw evidence | Own | Project | All | — |
| Approve investigation actions | Own | Own | Own | — |
| Manage incident status | Own | Project | All | — |
| Manage stakeholder access | — | Project | All | — |
| Manage project members and roles | — | Project | All | — |
| Manage project metadata | — | Project | All | — |
| Manage documents | — | Project | All | — |
| Manage skills | — | Project | All | — |
| Manage tool integrations | — | — | ✓ | — |
| View model configuration | — | — | ✓ | — |
| Manage users and global roles | — | — | ✓ | — |
| Generate postmortems | Own | Own | Own | — |
| Review postmortems | Own | Project | All | Published |
| View authorized reports | ✓ | ✓ | ✓ | ✓ |
| Manage Fault Lab | — | — | ✓ | — |

Permission scopes:

- **Own** — Incidents created by the current user.
- **Project** — Resources within a project where the user holds the relevant role.
- **All** — Resources across the platform.
- **Published** — Published content explicitly authorized for the current user.

Role permissions are subject to resource-level access restrictions. A stakeholder needs an explicit incident grant in addition to project membership.

## 5. Core Workflow

### 5.1 Incident Investigation Workflow

```mermaid
flowchart TD
    A[Create Incident] --> B{Input Type}
    B --> C[Manual Description]
    B --> D[Ticket ID]
    C --> E[Initialize Investigation]
    D --> E
    E --> F[Select Relevant Skills]
    F --> G[Collect Evidence]
    G --> H[Analyze Findings]
    H --> I[Present Results]
    I --> J{Engineer Decision}
    J -->|Provide Context| G
    J -->|Investigate Further| F
    J -->|Approve Action| K[Execute Action]
    K --> L[Verify Recovery]
    L -->|Unresolved| G
    L -->|Recovered| M[Resolve Incident]
    J -->|Resolve Manually| M
    M --> N[Generate Postmortem]
    N --> O[Review and Publish]
```

### 5.2 Incident Creation

An engineer can initiate an investigation through one of two entry points.

#### Manual Description

The engineer provides relevant incident information, including:

- Project (required).
- Affected services or infrastructure, if known.
- Incident title.
- Problem description.
- Observed symptoms.
- Approximate occurrence time.
- Additional context, if available.

#### Ticket ID

The engineer provides an existing ticket ID.

The system retrieves available ticket information from a configured ticket source and presents it for review before starting the investigation.

The engineer can supplement missing information or correct inaccurate details.

If the ticket cannot be retrieved, the system should explain the failure and allow manual input.

### 5.3 AI-assisted Investigation

Once an investigation starts, the AI agent should:

1. Understand the incident description and available context.
2. Identify relevant services and dependencies.
3. Retrieve applicable service documentation.
4. Select relevant investigation skills.
5. Determine which evidence is required.
6. Invoke authorized tools or MCP capabilities.
7. Analyze collected evidence.
8. Assess potential impact.
9. Identify and rank plausible root causes.
10. Present findings and recommended next steps.

The agent may repeat evidence collection and analysis as necessary within configured execution limits.

When available evidence is insufficient, the agent should explicitly communicate uncertainty and suggest further investigation.

### 5.4 Human-guided Investigation

The investigating engineer remains in control of the investigation.

The engineer can:

- Ask follow-up questions.
- Provide additional information.
- Challenge an existing hypothesis.
- Request evidence supporting a finding.
- Direct the agent toward a different investigation path.
- Request additional checks.
- Stop the current investigation activity.
- Accept or reject proposed actions.
- Confirm or reject a proposed root cause.

The investigation must retain previous context across interactions.

### 5.5 Action Execution and Verification

When the agent identifies a potential remediation, it should present:

- The proposed action.
- The reason for the action.
- Supporting evidence.
- Expected outcome.
- Potential risks.
- Recovery verification steps.

The engineer must explicitly approve any state-changing action before execution.

For v1.0, state-changing actions are restricted to the Fault Lab.

After execution, the system should collect additional evidence to determine whether the expected recovery occurred.

An action completing successfully does not automatically imply that the incident is resolved.

### 5.6 Incident Resolution and Postmortem

Once the engineer determines that an incident has been resolved, the system should generate a draft postmortem using the recorded investigation history.

The engineer can review, edit, and publish the postmortem.

Published reports become available to authorized users.

## 6. Incident Lifecycle

The MVP supports the following incident states.

| Status | Description |
|---|---|
| Open | The incident has been created. |
| Investigating | An investigation is in progress. |
| Mitigating | A remediation is being applied. |
| Monitoring | Recovery is being verified. |
| Resolved | The engineer has confirmed resolution. |
| Closed | The postmortem has been reviewed and the incident is complete. |

```mermaid
stateDiagram-v2
    [*] --> Open
    Open --> Investigating
    Investigating --> Mitigating
    Mitigating --> Monitoring
    Monitoring --> Investigating
    Monitoring --> Resolved
    Investigating --> Resolved
    Mitigating --> Investigating
    Resolved --> Investigating
    Resolved --> Closed
    Closed --> [*]
```

Incident status changes must be recorded in the incident timeline.

The AI agent may recommend status changes. The final resolution decision belongs to an authorized human user.

## 7. Features

Features 001–005 are complete. The next eight phases cover 006–040.
Give each independent capability a main specification. Extend completed
features in numbered sub-specifications such as 003-001, preserving the
original specification. Keep each change small enough for one reviewable
pull request, including relevant UI, backend, database changes, and tests.

Record audit events when each sensitive operation ships. Feature 040
brings those records together for review.

The [frontend architecture](../../architecture.md#frontend) describes the
shared stack and browser integration.

### 7.1 Platform and Access Management

| ID | Feature | Description | Status |
|---|---|---|---|
| 001 | [Backend Foundation](001-backend-foundation.md) | [Repository layout](001-001-monorepo-restructure.md), [Java packages](001-002-backend-package-structure.md), Spring Boot setup, database migrations, API errors, health checks, and testing. | Done |
| 002 | [Authentication](002-authentication.md) | OIDC sign-in, just-in-time user provisioning, shared login sessions, and sign-out. | Done |
| 003 | [Access Management](003-access-management.md) | Users, projects, membership, role assignments, and authorization. | Done |
| 004 | [Frontend Foundation](004-frontend-foundation.md) | Set up React, TypeScript, and Vite with a responsive shell, routing, shared components, a shared API client, and browser tests. | Done |
| 005 | [Access Management UI](005-access-management-ui.md) | Integrate sign-in, sign-out, session expiry, role-based navigation, project switching, and user and membership management with 002 and 003. | Done |

### 7.2 Phase 1 — Model Foundation

| ID | Feature | Description | Status |
|---|---|---|---|
| 006 | [Model Registry](006-model-registry.md) | Load providers and models from YAML at startup. Admins can inspect availability, context windows, output limits, and tokenizers through a read-only API and UI. | Draft |
| 007 | [Model Invocation + Project Chat](007-model-invocation-and-project-chat.md) | Project members, including stakeholders, can select an available model and send a custom prompt in an active project. Use Spring AI for one stateless request with standard or streamed replies, cancellation, and timeouts. | Draft |

### 7.3 Phase 2 — Incident & Conversation

| ID | Feature | Description | Status |
|---|---|---|---|
| 008 | Incident Management | Create, list, filter, inspect, and update incidents through their lifecycle. | Draft |
| 009 | Investigation Session | Start or resume an incident-scoped investigation and select its model. | Draft |
| 010 | Investigation Chat | Let engineers send prompts in an investigation, persist messages, stream replies, and restore multi-turn conversations. | Draft |
| 011 | Model Observability | Record per-call status, latency, token usage, and errors. Link calls to OpenTelemetry traces for admin review. | Draft |
| 012 | Token Budget | Count input tokens with the selected tokenizer, reserve output and safety margins, and reject oversized requests before contacting the provider. | Draft |
| 013 | Context Management | Assemble instructions, incident context, and recent messages within the budget from 012. Trim history as needed. | Draft |
| 014 | Context Compaction | Summarize older turns while preserving key facts, decisions, and references in the working context. | Draft |

### 7.4 Phase 3 — Tool & Fault Lab

| ID | Feature | Description | Status |
|---|---|---|---|
| 015 | Fault Lab Foundation | Run isolated simulated services and dependencies and reset the environment. | Draft |
| 016 | Failure Scenarios | Inject reproducible failures and define independent recovery criteria for each scenario. | Draft |
| 017 | Tool Registry | Describe tools, input schemas, required permissions, and risk levels. | Draft |
| 018 | Tool Execution | Authorize and run read-only tools with timeouts and structured results. State changes require 032 and 033. | Draft |
| 019 | MCP Integration | Connect to MCP servers and discover tools subject to the same registry and execution rules. | Draft |
| 020 | Observability Tools | Query logs, metrics, and traces from the Fault Lab through authorized tools. | Draft |

### 7.5 Phase 4 — AI Investigation

| ID | Feature | Description | Status |
|---|---|---|---|
| 021 | Agent Loop | Let the model choose read-only tools, evaluate results, and stop on completion, user interruption, or configured limits. | Draft |
| 022 | Evidence Management | Persist and inspect evidence and reference it from investigation findings. | Draft |
| 023 | Large Content Processing | Split, filter, and summarize oversized tool results such as logs while retaining source references. | Draft |
| 024 | Investigation Timeline | Show incident events, investigation activity, and decisions in chronological order. | Draft |
| 025 | Impact Assessment | Identify affected services, users, and business impact where evidence permits. | Draft |
| 026 | Root Cause Analysis | Generate competing hypotheses, test them against evidence, and flag unresolved uncertainty. | Draft |

### 7.6 Phase 5 — Knowledge Integration

| ID | Feature | Description | Status |
|---|---|---|---|
| 027 | Document Management | Manage project documents and operational knowledge. | Draft |
| 028 | Knowledge Retrieval | Find relevant project documents and include authorized excerpts in the investigation context. | Draft |
| 029 | Skill Management | Manage and apply reusable investigation instructions and workflows. | Draft |
| 030 | Ticket Integration | Retrieve incident context by ticket ID to start an investigation. | Draft |

### 7.7 Phase 6 — Remediation

| ID | Feature | Description | Status |
|---|---|---|---|
| 031 | Remediation Proposal | Propose actions with supporting evidence, risks, and a rollback plan. | Draft |
| 032 | Action Approval | Let engineers review, approve, or reject proposed state changes. | Draft |
| 033 | Action Execution | Execute approved actions within the Fault Lab and record their outcomes. | Draft |
| 034 | Recovery Verification | Collect fresh evidence and check it against recovery criteria. | Draft |

### 7.8 Phase 7 — Reporting

| ID | Feature | Description | Status |
|---|---|---|---|
| 035 | Investigation Report | Generate structured findings with evidence references. | Draft |
| 036 | Stakeholder View | Show authorized incident updates and reports in a read-only view. | Draft |
| 037 | Postmortem | Generate, edit, review, and publish postmortems from investigation history. | Draft |

### 7.9 Phase 8 — Administration

| ID | Feature | Description | Status |
|---|---|---|---|
| 038 | System Configuration | Manage external integrations and system-wide operational limits through the admin UI. | Draft |
| 039 | Usage & Cost | Aggregate model usage and estimated costs and manage quotas. | Draft |
| 040 | Audit Logging | Provide centralized review and search of sensitive operations, approvals, and administrative changes. | Draft |

## 8. Frontend Views

The web app uses a dark navigation sidebar, a light workspace, and indigo
accents for active controls. Show severity and status with text as well as
color. The project switcher sets the current context. Refresh navigation
and visible data when the project changes. Keep admin controls separate
from project actions.

Feature 004 provides a shell that runs without signing in. Feature 005
connects it to [authentication](002-authentication.md) and
[access management](003-access-management.md).

- Load `/api/v1/me` and all pages of `/api/v1/me/roles` and
  `/api/v1/me/permissions`. Display the name, falling back to email and
  then user ID. If grant loading fails, keep protected actions hidden
  and offer retry. Users without grants see a no-access message and can
  sign out.
- Apply global grants and grants for the selected project only. Admins
  can manage users and projects. Project owners can manage members only
  in projects they own.
- Refresh CSRF after sign-in and submit the protected logout form from
  002. On logout or session expiry, cancel pending requests, clear user
  data and CSRF state, and ignore late responses from the old session.
  Distinguish initial sign-out from expiry. A 403 shows a denial and
  preserves the session.

### 8.1 Common Views

| View | Purpose |
|---|---|
| Sign In | Start the backend OIDC flow with the configured identity provider. |
| Project Switcher | Select an accessible project and show actions allowed in that project. |
| Project Chat | Select an available model, send a prompt, choose a standard or streamed reply, stop generation, and inspect errors (007). |
| Dashboard | Display relevant incidents, statuses, and available actions. |
| Incident List | Browse and filter authorized incidents. |
| Incident Details | Display incident information, impact, status, and timeline. |
| Reports | Display authorized investigation reports and postmortems. |

#### Project Chat (007)

Check access to the active project on the server for both model selection
and prompt submission. Follow the [003 project access rules](003-access-management.md#32-permission-matrix).
Associate each call with the selected project ID and the authenticated user ID.
Expose only available model IDs and display names for selection. The full
Model Registry remains admin-only.

Each request sends only the current prompt to the selected model. Show
that the model cannot see project data or previous turns. Do not save chat
history, create incidents, invoke tools, or start investigations.

Answering questions such as “How is this project doing?” requires a later
read-only integration with project data. Limit any retrieved context to
records the caller can already view, including incident sharing and
publication restrictions for stakeholders.

### 8.2 On-call Engineer Views

| View | Purpose |
|---|---|
| Create Incident | Start an incident using a description or ticket ID. |
| Investigation Workspace | Interact with the AI agent and guide the investigation. |
| Evidence Panel | Inspect collected evidence and supporting references. |
| Action Review | Review proposed actions, risks, and expected outcomes. |
| Recovery Verification | Review evidence collected after remediation. |
| Postmortem Editor | Review, edit, and publish generated postmortems. |

The investigation workspace is the primary interface of the MVP.
Keep the incident number, title, severity, status, and investigator visible
above the conversation. Show tool activity inline and link findings to
their evidence. On desktop, place impact metrics, evidence, and the timeline
beside the conversation. On narrow screens, stack these sections and keep
the conversation readable without horizontal scrolling.

It should provide access to:

- Incident context and current status.
- Conversation history.
- Current investigation activity.
- AI findings and recommendations.
- Evidence references.
- Pending action approvals.
- Tool execution results.
- Incident timeline.

### 8.3 Project Owner Views

| View | Purpose |
|---|---|
| Project Dashboard | Monitor incidents in projects the user owns. |
| Project Settings | Manage project metadata and operational context. |
| Project Members | View members and manage project roles. |
| Document Management | Maintain project documentation, including service profiles. |
| Skill Management | Maintain project investigation skills. |
| Incident Access Management | Manage stakeholder visibility for individual incidents. |

### 8.4 Admin Views

| View | Purpose |
|---|---|
| User Management | Manage users and role assignments. |
| Project Management | Manage projects, ownership, and members. |
| Model Registry | Inspect configured providers, credential status, model availability, and token limits (006). |
| Model Calls | Review individual requests, latency, token usage, and failures (011). |
| System Configuration | Configure external integrations and system-wide operational limits (038). |
| Usage & Cost | Review aggregate usage, estimated costs, and quotas (039). |
| Integration Management | Configure tools, MCP servers, and ticket sources. |
| Audit Logs | Review administrative and sensitive operations. |
| Fault Lab | Start, inspect, and reset simulated incident scenarios. |

### 8.5 Stakeholder Views

| View | Purpose |
|---|---|
| Authorized Incidents | Display incidents explicitly shared with the stakeholder. |
| Incident Summary | Display current status, impact, and published updates. |
| Reports | Display authorized reports and published postmortems. |

Stakeholder views should use clear language and exclude sensitive operational details.

## 9. AI Agent Capabilities

### 9.1 Knowledge

Service documentation provides operational context that may assist investigations.

Examples include:

- Service descriptions.
- Architecture documentation.
- Service dependencies.
- Operational runbooks.
- Troubleshooting guides.
- Deployment procedures.
- Known failure patterns.

### 9.2 Skills

A skill defines reusable instructions for performing a specific investigation task.

Examples include:

- Investigate database connection exhaustion.
- Investigate message consumer lag.
- Investigate elevated API latency.
- Investigate downstream dependency failures.
- Analyze recent deployment changes.
- Verify service recovery.

The agent should select relevant skills based on the incident context.

Skills cannot grant additional permissions or override operational policies.

### 9.3 Tools

Tools provide executable capabilities that allow the agent to interact with external systems.

Examples include:

- Query service logs.
- Retrieve metrics.
- Inspect service health.
- Retrieve deployment history.
- Retrieve ticket information.
- Inspect service dependencies.
- Execute approved Fault Lab actions.

Each tool must have an explicit access policy and execution classification.

| Classification | Behavior |
|---|---|
| Read-only | May be executed automatically within the user's authorized scope. |
| State-changing | Requires explicit approval and must be restricted to the Fault Lab. |

### 9.4 MCP Integration

The platform supports MCP-based integrations for accessing external tools and resources.

The MVP should support at least one configured MCP server that provides investigation capabilities.

The backend must control which MCP capabilities are available to an investigation.

### 9.5 Investigation Boundaries

The AI agent must:

- Operate within the current user's permissions.
- Use only authorized tools and data sources.
- Respect configured execution limits.
- Distinguish evidence from assumptions.
- Communicate uncertainty.
- Request approval before state-changing operations.
- Preserve evidence references for reported findings.
- Treat retrieved documents and external tool outputs as untrusted content.

## 10. Investigation Records and Evidence

All investigation interactions must be persisted and associated with the relevant incident.

The system should record:

| Record | Content |
|---|---|
| User messages | Engineer instructions, questions, and additional context. |
| Assistant messages | Responses, findings, explanations, and recommendations. |
| Skill usage | Selected skills and their versions. |
| Tool calls | Tool names, sanitized inputs, timestamps, and execution status. |
| Tool results | Sanitized results or references to stored results. |
| Evidence | Relevant observations and their original sources. |
| Findings | Hypotheses, confirmed findings, and supporting evidence. |
| Decisions | Engineer decisions and investigation direction changes. |
| Approvals | Approved or rejected actions, approver, and timestamp. |
| Execution results | Action outcomes and recovery verification results. |
| Status changes | Previous status, new status, actor, and timestamp. |

Persisted records should support investigation recovery, auditing, report generation, and postmortem creation.

Sensitive values, credentials, and secrets must be excluded or redacted before persistence.

## 11. Reports and Postmortems

### 11.1 Investigation Report

An investigation report summarizes the current investigation state and can be generated before an incident is resolved.

It should include:

- Incident summary.
- Current status.
- Impact assessment.
- Key observations.
- Potential root causes.
- Supporting evidence.
- Confirmed findings.
- Actions taken.
- Outstanding questions.
- Recommended next steps.

### 11.2 Postmortem

A postmortem is generated after incident resolution.

It should include:

- Executive summary.
- Incident duration.
- Customer and business impact.
- Detection and response timeline.
- Root cause or remaining uncertainty.
- Contributing factors.
- Investigation summary.
- Mitigation and resolution actions.
- Recovery verification.
- What went well.
- What could be improved.
- Recommended follow-up actions.
- Supporting evidence and references.

Generated postmortems must be reviewed by a human before publication.

The system must not invent missing information or present unverified conclusions as established facts.

## 12. Fault Lab

### 12.1 Purpose

The Fault Lab enables repeatable testing of the complete investigation workflow without requiring access to production systems.

It provides a way to evaluate whether the AI agent can investigate an observable failure, identify its cause, recommend an appropriate action, and verify recovery.

### 12.2 Initial Scenarios

The MVP should include a small set of reproducible failure scenarios.

| ID | Scenario | Observable Symptoms |
|---|---|---|
| FL-001 | Database connection pool exhaustion | Increased latency, connection timeouts, and request failures. |
| FL-002 | Message consumer lag | Growing message backlog and delayed event processing. |
| FL-003 | Downstream service degradation | Increased response times, dependency timeouts, and application errors. |

### 12.3 Scenario Definition

Each scenario should define:

- Initial healthy state.
- Failure conditions.
- Known root cause.
- Expected symptoms.
- Available evidence.
- Expected impact.
- Supported remediation actions.
- Recovery criteria.
- Reset procedure.

The known root cause and expected remediation must remain inaccessible to the investigation agent during evaluation.

### 12.4 Evaluation

The Fault Lab should support collecting the following evaluation metrics:

- Time to first impact assessment.
- Time to identify a supported root cause.
- Time to recovery.
- Root cause identification accuracy.
- Evidence traceability.
- Number of tool calls.
- Number of investigation turns.
- Model token usage and estimated cost.
- Remediation success rate.
- Recovery verification accuracy.

The initial release establishes a baseline for future improvements.

## 13. Constraints and Invariants

### 13.1 Investigation Ownership

- Each incident belongs to one project and can affect zero or more services.
- Each incident has exactly one assigned investigator.
- The incident creator becomes the assigned investigator.
- Each incident has one investigation session.
- An investigation supports multiple conversation turns.
- Investigation ownership remains unchanged throughout the incident lifecycle.
- Only the assigned investigator can interact with the investigation and approve its actions.

### 13.2 Human Control

- The AI agent cannot independently approve its own actions.
- State-changing actions require explicit human approval.
- Approval applies only to the specific action and parameters presented to the engineer.
- Changes to an approved action require a new approval.
- The AI agent cannot independently declare an incident resolved.
- Human users retain the final decision on investigation direction and resolution.

### 13.3 Security and Privacy

- All protected resources require authentication. Only explicitly public endpoints such as the health check and sign-in flow allow anonymous access.
- The backend acts as a Backend for Frontend (BFF). Spring Security handles the OIDC authorization code flow with PKCE, exchanges the code, and validates tokens on the server. The frontend receives no OIDC tokens.
- On first sign-in, the backend creates a PostgreSQL user keyed by issuer and subject. Subsequent sign-ins update the display name and email while preserving the local user ID.
- Spring Session stores login sessions in Redis so backend instances can share them. The idle timeout defaults to 30 minutes and is configurable. An expired session requires reauthentication.
- Session cookies use HttpOnly and SameSite=Lax, with Secure enabled in production. State-changing requests require CSRF protection.
- Authentication failures must never grant access. Logs must exclude passwords, tokens, and session IDs.
- Authorization must be enforced by the backend.
- Access must be restricted by role, project membership, and resource ownership.
- Stakeholders can access only explicitly authorized incidents and published content.
- Credentials and secrets must be protected.
- Sensitive information must be redacted before logging or model submission.
- No data may be sent to unapproved destinations.
- Skills, documents, and model outputs cannot override authorization policies.

### 13.4 Evidence and Reliability

- Every reported factual finding must be traceable to supporting evidence.
- Hypotheses must be distinguishable from confirmed findings.
- Missing telemetry must not be interpreted as evidence of normal operation.
- Failed tool calls must be visible to the investigating engineer.
- Partial data source failures should not discard the entire investigation.
- Investigation history must survive application restarts.
- Interrupted investigations must be recoverable.
- Retried operations must not cause duplicate state-changing effects.

### 13.5 Operational Boundaries

- State-changing actions are restricted to the Fault Lab.
- Tool execution must respect configured timeouts.
- Investigation loops must have configurable execution limits.
- Model usage must be observable.
- External integration failures must be handled explicitly.

## 14. Out of Scope

The following capabilities are intentionally excluded from v1.0.

### 14.1 Incident Management

- Engineer handoffs.
- Incident reassignment.
- Multiple investigators working on the same incident.
- Multiple investigation sessions per incident.
- On-call scheduling and rotation management.
- Automated incident escalation.
- Advanced incident correlation.
- Major incident coordination workflows.

### 14.2 AI and Automation

- Multi-agent orchestration.
- Fully autonomous incident resolution.
- Autonomous production remediation.
- Automated source code modification.
- Automated pull request generation.
- Model fine-tuning and training.
- Self-modifying investigation skills.
- Automated learning from historical incidents.
- Advanced historical incident similarity search.

### 14.3 Authentication and Administration

- Custom role creation.
- Advanced permission policy editors.
- Multiple identity provider management.
- Password management and MFA configuration within Incident Copilot.
- SCIM user synchronization and bearer token access to business APIs.
- Enterprise organization management.
- Multi-tenant SaaS support.
- Billing and subscription management.

### 14.4 External Integrations

- Multiple ticketing platform integrations.
- Comprehensive observability platform support.
- Automatic incident creation from monitoring alerts.
- Slack, Microsoft Teams, and email notifications.
- Dynamic third-party MCP marketplace.
- Custom plugin development platform.

### 14.5 Reporting and Collaboration

- Real-time multi-user collaboration.
- Stakeholder messaging.
- Automated postmortem distribution.
- Follow-up task assignment and tracking.
- Advanced analytics dashboards.
- Organization-wide incident trend analysis.

### 14.6 Infrastructure

- Production-grade high availability.
- Multi-region deployment.
- Automated disaster recovery.
- Large-scale distributed load testing.
- Production infrastructure modification.

## 15. Release Criteria

The MVP is considered complete when the following criteria are satisfied.

### Authentication and Authorization

- [ ] Developers can start Redis and a preconfigured Keycloak realm, client, and test user with Docker Compose and configure OIDC through environment variables.
- [ ] Users can sign in through Keycloak and sign out through OIDC. Signing out invalidates the current Redis session and clears its cookie.
- [ ] The backend validates access tokens during sign-in.
- [ ] Concurrent or repeated sign-ins for the same issuer and subject produce one local user with no initial business role.
- [ ] `GET /api/v1/me` returns the signed-in user's local ID, display name, and email.
- [ ] A valid login session works across backend instances and survives a backend restart. It expires after the configured idle timeout.
- [ ] Unauthenticated business API requests return HTTP 401 in the Backend Foundation error format. The health check remains public.
- [ ] Protected writes without a valid CSRF token are rejected.
- [ ] All four roles have functional role-specific interfaces.
- [ ] Unauthorized resource access is rejected by the backend.
- [ ] Stakeholders can use Project Chat without an incident grant.
- [ ] Stakeholders cannot access internal investigation details.

### Incident Investigation

- [ ] Engineers can create incidents using manual descriptions.
- [ ] Engineers can create incidents using ticket IDs.
- [ ] The agent can retrieve relevant service documentation.
- [ ] The agent can select and apply investigation skills.
- [ ] The agent can collect evidence through tools and MCP.
- [ ] The agent can present impact assessments and potential root causes.
- [ ] Engineers can guide investigations through multiple conversation turns.
- [ ] Investigations can be resumed after leaving the application.
- [ ] Investigation records survive application restarts.

### Knowledge Management

- [ ] Project owners can manage documents for their projects.
- [ ] Project owners can manage investigation skills.
- [ ] Unauthorized users cannot modify project knowledge.
- [ ] The agent can use updated documents and skills.

### Remediation

- [ ] Engineers can review, approve, and reject proposed actions.
- [ ] No state-changing action executes without approval.
- [ ] Approved actions can be executed within the Fault Lab.
- [ ] The system can verify recovery using newly collected evidence.
- [ ] Failed remediation attempts are recorded and can be investigated further.

### Reporting

- [ ] Investigation reports contain supporting evidence references.
- [ ] Stakeholders can view authorized incident updates and reports.
- [ ] Postmortems can be generated from investigation history.
- [ ] Generated postmortems can be edited and published.
- [ ] Sensitive investigation details are excluded from stakeholder-facing content.

### Fault Lab and Evaluation

- [ ] At least three reproducible failure scenarios are available.
- [ ] Each scenario can be started, reset, and replayed.
- [ ] Each scenario has independently defined recovery criteria.
- [ ] The agent can complete an investigation against each supported scenario.
- [ ] At least one insufficient-evidence scenario is evaluated.
- [ ] Investigation quality and execution metrics are recorded.
- [ ] At least one complete workflow from failure injection to published postmortem is demonstrated successfully.

## 16. Open Questions

### Product

- [x] A user can hold multiple roles. Each grant retains its [permission scope](003-access-management.md#32-permission-matrix).
- [ ] Should project owners be able to publish postmortems created by other engineers?
- [ ] Should investigation reports require explicit publication before stakeholder access?
- [ ] Can a closed incident be reopened?
- [ ] How should incident severity be classified?

### AI Investigation

- [ ] How should the agent determine which skills to use?
- [ ] What evidence is sufficient to confirm a root cause?
- [ ] How should competing hypotheses be ranked?
- [ ] How should long investigation conversations be summarized?
- [ ] What limits should apply to investigation time, tool calls, and model usage?

### Integrations

- [ ] Which model provider should be supported initially?
- [ ] Should the initial ticket integration use a real provider or a simulated ticket service?
- [ ] Which observability data sources should the Fault Lab expose?
- [ ] Which capabilities should be provided through MCP?

### Data and Security

- [ ] How long should investigation records be retained?
- [ ] Should evidence be stored as snapshots, references, or both?
- [ ] Which information must be redacted before model submission?
- [ ] How should sensitive evidence be excluded from published reports?

## 17. Delivery Milestones

| Features | Demonstrable outcome |
|---|---|
| 001–003 | The backend authenticates users and enforces project access. |
| 004 | Open and navigate the responsive shell on phones and desktops without signing in or running the backend. |
| 005 | Sign in locally through Keycloak, switch projects, and verify role-specific screens with different accounts. |
| 006–007 | As a project member, select a model in Project Chat, send a custom prompt, and stop a streamed reply. |
| 008–010 | As an engineer, create an incident, select a model, ask follow-up questions, and resume the conversation after a restart. |
| 011–012 | Inspect call latency, usage, and failures. Verify that oversized requests never reach the provider. |
| 013–014 | Continue an investigation as incident context is added and older turns are summarized. |
| 015–020 | Reproduce a Fault Lab failure, inspect it through read-only tools, and reset the environment. |
| 021–026 | Guide an agent through a failure and inspect its timeline, evidence, impact assessment, and root cause hypotheses. |
| 027–030 | Start from a ticket and use project documents and skills during an investigation. |
| 031–034 | Review a proposed fix, approve it, execute it in the Fault Lab, and verify recovery. |
| 035–037 | Generate a report, share authorized updates, and publish a postmortem. |
| 038–040 | Configure integrations and operational limits, review usage and costs, manage quotas, and inspect audit records. |

### Browser verification

Use Vitest for component states and API handling. In 004, use Playwright
to verify routing and responsive layouts. In 005, verify the Keycloak
round trip, project isolation, access denials, and session expiry with
a pending request. Test grants beyond the first page and failed grant loads.
In 007, verify Project Chat access for each project role and admins.
Deny non-members access to other projects and block chat in disabled
projects. Verify that stakeholders can send prompts without gaining access
to model configuration or investigations. Test standard and streamed
replies, cancellation, timeouts, and provider errors. Confirm that a second
request sends no previous turns. Use controlled responses so browser tests
run without live credentials. Verify a configured provider separately by
sending a prompt through Project Chat.
