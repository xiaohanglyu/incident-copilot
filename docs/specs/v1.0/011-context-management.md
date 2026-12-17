# 011 - Context Management

## Goal

Let the investigator ask about the current incident in any investigation session without repeating the report.

## Requirements

### Global system prompt

- Use one investigation system prompt across all projects.
- Configure its location in `application.yml` under `incident-copilot.ai.investigation.system-prompt`.
- Default to `classpath:prompts/investigation.md`. Allow a local `file:` override.
- Load the UTF-8 text once at startup. Fail startup if the resource is missing, unreadable, or blank.
- The bundled prompt guides the assistant to distinguish reported facts from hypotheses,
  identify missing evidence, and suggest the next check without inventing observations.

### Investigation context

Use the same context builder for streamed and non-streamed replies. For each accepted
Send, assemble the following messages in order.

| Order | Role | Content |
| --- | --- | --- |
| 1 | System | Global investigation instructions |
| 2 | User | Current incident details in a labeled, structured data block |
| 3 | User and assistant | All completed question and answer pairs from this session in sequence order |
| 4 | User | The current prompt, unchanged and included once |

- Use the incident as it stands when the backend accepts the message, including any status change caused by that Send.
- Include the incident number, title, status, severity, and description.
- Include affected services, symptoms, occurrence time, and additional context when provided.
- Treat report text as data. Escape field values so they cannot create message roles or alter the system prompt.
- Exclude both messages of a turn whose reply is pending, failed, or interrupted.

## Constraints

- Build context on the server after checking project access and investigation permissions.
- For an existing session, verify that it belongs to the requested incident.
- Reject client-supplied system instructions, incident overrides, and conversation history.
- Keep the system prompt and incident block out of saved chat messages, logs, traces, and error responses.
- Preserve the existing chat API and storage schema.
- Project Chat continues to send only the user's current prompt.
- Exclude project-specific instructions, temperature controls, tools, shared memory, token budgeting, and history compaction.

## Acceptance Criteria

Verify message content and order at a test provider without relying on generated wording.

- [ ] The first Send from `OPEN` supplies the bundled instructions, the incident with status `INVESTIGATING`, and the question in that order.
- [ ] Editing the report replaces the incident block on the next Send without adding a chat message.
- [ ] A new session receives the current incident and no turns from another session.
- [ ] Switching models preserves the completed turns of the selected session in order.
- [ ] A follow-up after an interrupted reply omits both the question and the partial answer from that turn.
- [ ] A description containing a fake system message stays inside the incident data block.
- [ ] A request with a client-supplied system message is rejected before any provider call.
- [ ] A request for a session belonging to another incident makes no provider call.
- [ ] An identical conversation produces the same message sequence in both response modes.
- [ ] Reloading history shows only the investigator's messages and assistant replies.
- [ ] Changing an external prompt file affects all projects only after restart.
- [ ] A blank configured prompt prevents startup.
- [ ] A Project Chat request contains a single user message.
