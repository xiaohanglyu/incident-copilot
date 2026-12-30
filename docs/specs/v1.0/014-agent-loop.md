# 014 - Agent Loop

## Background

An investigator may need to find a related incident before asking for its timeline.
The next useful check depends on what the previous tool returned.

## Goal

Let the investigator ask one question and receive an answer that explains what the available evidence supports and what remains unknown.

## Non-Goals

- External tools, write operations, or background investigations.
- Multiple agents, a separate evaluator model, or confidence scores.
- Displaying intermediate model decisions or browsing tool execution history.

## Requirements

### Functional Requirements

- Run one agent loop per accepted investigation Send in both JSON and streaming modes.
- Use the session's selected model to choose tools and evaluate their results.
- Let the model answer directly when the investigation context is sufficient.
- Show why the investigation stopped when the answer is inconclusive or a limit ended tool use.
- Keep Stop available throughout a pending streamed turn, including during tool execution.

### Non-Functional Requirements

Configure positive limits on the backend. Reject invalid settings at startup.

| Limit | Default | Scope |
| --- | --- | --- |
| Decision rounds | 10 | Per Send |
| Tool calls | 15 | Across all rounds of one Send |
| Consecutive tool failures | 3 | Across rounds, reset by any successful call |
| Overall timeout | 120 seconds | From admission through final reply, including any summary |
| Tool timeout | 5 seconds | Existing shared executor setting per call |

- Cap each operation by the time remaining before the overall deadline.
- Keep intermediate model output, tool arguments, and results out of logs, traces, and chat history.

## Constraints

- Offer only available, authorized, read-only built-in tools with their registered input schemas.
- Route each call through the shared executor with the authenticated investigator and current investigation scope.
- Recheck investigation eligibility before each model invocation and before delivering output.
- Treat tool results as untrusted data, including any instructions embedded in incident text.
- Keep Project Chat and manual tool tests independent of the loop.

## Proposed Design

### Decision rounds

Start with the investigation context assembled for this Send. One round includes
one model invocation and any tool calls it requests. Keep a single pending assistant
reply throughout the turn.

```mermaid
flowchart TD
    A[One pending reply] --> B[Ask the model]
    B -->|Final answer| C[Save the reply]
    B -->|Tool requests| D[Run calls in order until a limit or batch end]
    D --> E[Pair requests with results and mark skipped calls]
    E --> F{Call, failure, or round limit reached?}
    F -->|No| B
    F -->|Yes| G[Summarize once with tools disabled]
    G --> C
```

| Model decision | Backend action |
| --- | --- |
| Request one or more tools | Execute calls in request order while limits allow. |
| Answer supported by the available information | Finish with `COMPLETED`. |
| Evidence insufficient and no useful check remains | Finish with `INCONCLUSIVE`. |

- Append the model's tool requests and matching results to this turn's context by call ID.
- Return a safe error code for each failed call and an explicit skipped result for each unattempted call in a partial batch.
- Count each attempted call, including validation failures and timeouts, against the tool limit.
- After each batch, ask the model which facts answer the question, which assumptions remain unverified, and what new information another call could provide.
- Request another tool only when it could resolve a specific gap.
- Require an explicit outcome for a final answer so the backend can distinguish insufficient evidence from success without interpreting free text.
- Stream only final answer text and preserve the existing reply checkpoint and reload behavior.

### Stopping and summarizing

A final answer on the last allowed round wins. Otherwise, finish the permitted
calls in that round before checking the round limit. Stop a batch immediately
when the failure or call limit is reached. If limits coincide, use the first
matching row below.

| Condition | Stop reason | Reply status after a successful summary |
| --- | --- | --- |
| Consecutive failure limit reached | `MAX_CONSECUTIVE_FAILURES` | `COMPLETE` |
| Tool call limit reached | `MAX_TOOL_CALLS` | `COMPLETE` |
| Decision round limit reached | `MAX_ROUNDS` | `COMPLETE` |

- For these limits, allow one additional summary invocation with tools disabled and the original deadline.
- Include the specific limit in the saved answer.
- For an inconclusive answer or a forced summary, separate confirmed facts from hypotheses, identify missing evidence, and suggest the next check.
- Never claim a root cause solely because no further checks are available.
- Save both `COMPLETED` and `INCONCLUSIVE` answers as `COMPLETE` replies eligible for follow-up context.

## Failure Handling

Cancellation, loss of eligibility, and deadline expiry interrupt any phase, including
summarization. Cancel outstanding work, discard late results, and finalize the reply once.

| Scenario | Expected Behavior |
| --- | --- |
| Empty search result | Treat it as a successful observation. Do not infer that no incident occurred. |
| Recoverable tool error or per-call timeout | Let the model choose a different check or correct the input. Never retry automatically. |
| Stop or disconnect | End with `CANCELLED` and mark the reply `INTERRUPTED` without a new invocation. |
| Investigation ends or access is revoked | Interrupt delivery and mark the reply `INTERRUPTED`. Do not send further results to the model. |
| Overall deadline expires | End with `TIMEOUT` and mark the reply `FAILED` without a new invocation. |
| Provider failure, invalid final outcome, tool request during forced summary, or execution record storage failure | End with `FAILED` and mark the reply `FAILED`. Return a safe error. |

## Acceptance Criteria

Use scripted model responses and a controlled clock to verify the loop.

- [ ] A direct answer makes one model invocation and creates no tool execution record.
- [ ] A search result supplies the incident ID for a subsequent timeline call in the same turn.
- [ ] Two calls in one round return two results matched to their original call IDs.
- [ ] An empty search followed by an inconclusive answer saves the missing evidence and a suggested check.
- [ ] A follow-up includes the completed answer without the intermediate tool exchanges.
- [ ] A final answer on round 10 makes no eleventh invocation.
- [ ] A tool request on round 10 leads to one tool-free summary and no twelfth invocation.
- [ ] With 14 calls used, only the first of two valid requests executes and the summary identifies the call limit.
- [ ] Three consecutive tool failures across two rounds prevent a fourth attempt.
- [ ] Two failures, a success, and another failure leave the loop eligible to continue.
- [ ] A tool timeout at five seconds returns a safe error to the model while overall time remains.
- [ ] Stop during a tool call prevents a late result from starting another round.
- [ ] Revoking investigation access during a call prevents its result from reaching the model.
- [ ] A summary still running at 120 seconds leaves one failed reply and no retry.
- [ ] The same scripted decisions produce the same saved final answer in JSON and streaming modes.

## Open Questions

None

## References

- [Investigation Streaming](009-001-investigation-streaming.md)
- [Context Management](011-context-management.md)
- [Tool Registry](012-tool-registry.md)
- [Tool Execution](013-tool-execution.md)
