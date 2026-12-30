# 018-001 - Skill Discovery & Agent Integration

## Background

An investigator may request a specific procedure or let the agent select one as evidence emerges. Sending every procedure on every model call consumes context and can expose unrelated instructions.

## Goal

Let the assigned investigator and the existing agent loop load authorized project skills for one Investigation Chat Send and review which versions were used.

## Non-Goals

- Project Chat, automatic carryover between Sends, and separate agents.
- Running scripts, accessing local files, or granting permissions through instructions.
- Exposing internal model reasoning or raw tool output in the conversation.

## Requirements

### Functional Requirements

- Offer $ autocomplete for enabled project skills alongside @ document mentions. Show display name, technical name, and description.
- Allow manual selection and automatic selection in the same Send. Load required manual selections before the first model decision.
- Show the model only eligible project skill names and descriptions until it requests the complete instructions.
- Apply the same behavior to JSON and streaming Sends, including investigations in the Fault Lab.
- Display a load event with name, actual version, manual or automatic trigger, timestamp, and outcome. Preserve events on reload.

### Non-Functional Requirements

- Use `org.springaicommunity:spring-ai-agent-utils:0.13.0` behind the existing CopilotTool interface.
- Apply shared timeouts, cancellation, result size limits, and tool execution accounting. Discard late output.
- Keep skill bodies, arguments, credentials, and raw tool results out of logs, traces, and persisted chat history.

## Constraints

| Check | Rule |
| --- | --- |
| Caller | Require CONTINUE_INVESTIGATION as the assigned investigator. Skill management and catalog access confer no execution privilege. |
| Scope | Resolve the active project, investigating incident, and matching session from authenticated context. |
| Selection | Offer enabled, undeleted project skills only. Global skills enter through pinned references. |
| Limits | Default to three distinct project skills per Send, configurable on the backend. Manual selections count first. Global pins do not consume extra slots. |
| Authority | System rules and backend controls take precedence, followed by the investigator's request, local instructions, and global instructions. |

Surface unresolved conflicts at the same priority and ask for clarification before proceeding with conflicting steps.
Treat loaded content as untrusted guidance. Every recommended tool still requires its own availability and permission checks.

## Proposed Design

### Discovery and selection

Register one read-only `load_skill` adapter at startup. Build the SkillsTool callback from authorized project versions for the current Send using `addSkill(name, description, content)`.
Expose the scoped catalog in the current model request only. Rebuild it when access changes. Omit the callback when no skills qualify.
Pass only validated metadata to the catalog and escape markup. Do not register shell, filesystem, or subagent callbacks.

Use the investigation session prefix `/api/v1/projects/{projectId}/incidents/{incidentId}/investigation-sessions/{sessionId}`.

| Interface | Input | Output |
| --- | --- | --- |
| GET /skill-mentions | q, page, size | Eligible project skills with skillId, name, displayName, description, and current version. Use zero-based pages, default 10, maximum 100. |
| Send in either mode | Existing request plus optional ordered skillMentions containing skillId values | Existing reply and authorized load summaries. Omitted selections preserve automatic discovery. |
| load_skill | JSON object with name | Selected project version, labeled instruction sections, and recommended tools through the shared executor. |

### Send lifecycle

```mermaid
sequenceDiagram
    actor User as Investigator
    participant Agent as Agent loop
    participant Exec as Tool Execution
    participant Skill as SkillsTool adapter
    participant Model
    User->>Agent: Send with optional skill selections
    Agent->>Agent: Validate scope, count, and size
    opt Manual selection
        Agent->>Exec: Load required skills in order
        Exec->>Skill: Resolve authorized project versions
        Skill-->>Exec: Pinned instruction sections
        Exec-->>Agent: Required guidance or failure
    end
    alt Required load failed
        Agent-->>User: Fail turn before model invocation
    else Ready
        Agent->>Model: Send scoped catalog and any manual guidance
        opt Model selects another skill
            Model-->>Agent: Request load_skill
            Agent->>Exec: Check limits and execute
            Exec->>Skill: Resolve permitted version
            Skill-->>Exec: Instruction sections
            Exec-->>Agent: Record outcome and return result
            Agent->>Agent: Recheck access and deduplicate pins
            Agent->>Model: Continue with authorized guidance
        end
        Model-->>Agent: Final answer
        Agent-->>User: Answer and load summaries
    end
    Agent->>Agent: Discard per-Send instructions
```

| Step | Behavior |
| --- | --- |
| Admission | Resolve manual selections, deduplicate by project skill ID, and validate count, scope, enabled state, and composed size before starting the turn. |
| Manual load | Invoke the shared executor in selection order before calling the model. Stop if a required load fails. |
| Automatic load | Resolve the selected name within this Send. Validate eligibility and pin the version before mapping name to the library's command argument. Decode its response as text. |
| Compose | Expand global versions in reference order followed by local guidance. Keep a shared global version once in first-use order. Label and preserve distinct versions. |
| Repeated selection | Reuse the loaded project version without adding its body again. Count actual tool requests under the existing loop limits. |
| Next model call | Keep the versions selected for this Send. Recheck current access and enabled state. Drop revoked project instructions and rebuild shared sections from remaining authorized skills. |
| Completion or Stop | Discard loaded instructions and the scoped catalog. Resolve current versions afresh on the next Send. |

Use the existing executor for every actual load. Preserve its result-size check and reject oversized instructions without silently truncating steps.
Associate a `skill_load` record with the corresponding `tool_execution` ID. Store the verified skill version ID and trigger type MANUAL or AUTOMATIC. Read time, status, and error code from the execution.
Keep unsuccessful attempts without verified identifiers in the execution audit only. Preflight rejection creates no tool execution.

## Failure Handling

| Scenario | Expected Behavior |
| --- | --- |
| Manual selection missing, inaccessible, disabled, oversized, or over the limit | Reject before accepting the Send. Return a safe error and allow correction. |
| Required load fails after admission | Fail the turn without starting a model decision or leaving a pending reply. |
| Unknown automatic selection or library reports a missing skill | Record a failed attempt. Do not treat a missing-skill message as instructions. |
| Automatic load exceeds the count or byte limit | Return a bounded tool error. Let the loop continue within existing limits. |
| A recommended tool is unavailable | Continue with permitted alternatives and disclose missing evidence. |
| Project skill disabled or deleted during the Send | Reject further loads and exclude its instructions before the next model request. |

## Acceptance Criteria

- [ ] Two projects with identically named skills never see each other's descriptions or instructions.
- [ ] An empty project can send a message without constructing an empty SkillsTool.
- [ ] A user with management rights alone cannot invoke load_skill in another investigator's session.
- [ ] Selecting a disabled skill from stale autocomplete results prevents admission.
- [ ] A manual selection is available on the first model call and counts toward the three-skill default.
- [ ] A fourth distinct manual selection is rejected before any model call.
- [ ] Automatic selection exposes only the requested skill body.
- [ ] A missing skill produces a failure record and no fabricated success.
- [ ] Loading the same skill twice injects its body once.
- [ ] Two project skills sharing the same global version inject that version once. Different pinned versions remain distinct.
- [ ] Editing a loaded skill affects the next Send while disabling it removes its guidance before the next round.
- [ ] A shared section remains available through another enabled project skill after one is revoked.
- [ ] An instruction requesting an unauthorized operation cannot bypass the executor.
- [ ] A fresh Send starts without previous skill bodies. Both reply modes retain the prior load summaries.

## Open Questions

None

## References

- [Skill Management](018-skill-management.md)
- [Tool Execution](013-tool-execution.md)
- [Agent Loop](014-agent-loop.md)
- [SkillsTool 0.13.0](https://github.com/spring-ai-community/spring-ai-agent-utils/blob/v0.13.0/docs/tools/SkillsTool.md)
