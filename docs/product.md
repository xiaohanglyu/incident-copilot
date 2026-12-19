# Product

## Which problems are we solving?

When an unfamiliar service fails, the on-call engineer often has to find
someone who knows it. Even after that person helps resolve the incident,
the next engineer facing a similar incident may start with little guidance
from the previous investigation.

- **Frequent escalation.** On-call engineers, especially those new to a
  service, often have to escalate to a senior engineer or manager.
  Finding that help delays recovery and interrupts the same people repeatedly.
- **Impact is unclear early on.** In the first minutes, engineers often can't
  tell which services, users, or business functions are affected. Urgency,
  mitigation, and communication are decided on guesses.
- **Stale runbooks.** Runbooks rarely keep pace with service changes. When
  instructions are missing or outdated, engineers have to ask someone which
  steps still apply.
- **Lessons get lost.** The team may discover which signal pointed to the
  cause, which checks ruled out other explanations, and which action worked.
  Those details rarely reach the next engineer facing similar symptoms.
- **Status requests interrupt recovery.** Each time a stakeholder asks what
  happened or when service will return, the on-call engineer has to pause
  the investigation to answer.
- **Postmortems take hours to reconstruct.** After recovery, engineers piece
  together the timeline from chat, dashboards, and memory. As a result,
  postmortems are often delayed, incomplete, or skipped.
- **Sensitive data limits AI use.** Logs and metrics can contain data that
  engineers cannot share with external AI services. This limits what they
  can ask general-purpose assistants to investigate.
- **Incident decisions are hard to audit.** Records may show when a service
  recovered but leave gaps about who took an action, when they took it,
  and why. Those gaps make it difficult to meet audit requirements.

## Who are we solving this for?

### On-call engineer

Investigates the incident and coordinates the immediate response.

- Needs to know which services, users, and business functions are affected,
  when the impact began, and whether it is getting worse.
- Needs to identify a safe way to limit the impact, such as rolling back
  a recent deployment, even while the cause is still under investigation.
- Needs enough context to investigate an unfamiliar service and enough
  evidence to judge whether a suspected cause fits the symptoms.
- Needs to see what a proposed action will change and what risks it carries.
  The system executes a production change only after an authorized responder
  approves it.
- After recovery, needs a postmortem draft with a timeline of observations,
  decisions, and actions that they can review while the details are fresh.

### Stakeholder

Engineering managers and business owners responsible for affected services
or business functions.

- During the incident, needs to know who is affected, what the team is doing,
  and when the next update is due. If the team has a reliable recovery
  estimate, it should be included.
- After recovery, needs to understand what happened, how service was restored,
  what is known about the cause, and what the team will do to reduce the
  risk of recurrence.

### Project owner

Maintains operational knowledge for a project and helps engineers respond to incidents across its services and infrastructure.

- Needs to keep the service profile and runbook accurate so the on-call
  engineer can find the right dashboards, dependencies, and recovery steps.
- Defines which actions the system may execute for the service and who
  can approve them.
- After an incident, needs to see which instructions were missing or
  outdated and review proposed updates while the evidence is still available.

## How do we solve it?

The system works the way an experienced engineer does. It forms hypotheses
from what the team already knows (runbooks, past postmortems, and recent
changes), then looks for evidence that supports or rules them out. Every
conclusion it presents cites that evidence, including what was checked and
did not fit.

### Start

A monitoring alert or ticket can open an incident. An engineer can also
open one manually.

- If an alert or ticket relates to an existing incident, the system links
  it to that incident instead of opening a duplicate. An engineer can move
  it to a different incident or split it into a new one.
- When an incident is at or above the configured severity, whether when it
  opens or after it is escalated, the system automatically begins a read-only
  investigation. For lower-severity incidents, an engineer can start the
  investigation on demand.

### Assess impact

The impact covers which services, users, and business functions are
affected, when it began, and whether it is growing. The system assesses it
automatically when it can, and an engineer can assess it directly.

- The system uses the service knowledge that project owners maintain, such
  as runbooks and service profiles, to decide which signals indicate impact.
  Without that knowledge, it falls back to general signals such as error
  rates, traffic, and dependencies, and marks the estimate as less certain.
- Each part of the estimate cites the signals it is based on. When the data
  cannot show whether something is affected, the estimate says so.
- The estimate is updated as the incident develops.
- An engineer can assess the impact or correct the system's estimate.
  The engineer's assessment takes precedence, and every change is recorded.
- If the impact suggests a different severity, the system recommends the
  change; an engineer decides.

### Mitigate

The system proposes actions that can limit the impact, such as rolling back
a recent deployment, without waiting for the root cause to be confirmed.

- Each proposal states what it will change, the evidence that it may help,
  its risk, and how to undo it.
- Every action that changes production requires approval from an authorized
  responder. Initially, this is the on-call engineer handling the incident.
- Approved actions on the service's whitelist are executed by the system.
  Other approved actions are carried out by an engineer.
- After an action, the system checks whether the impact is decreasing and
  reports the result.
- Engineers can record actions they took outside the system, so the
  timeline stays complete.

### Investigate

The system looks for the root cause using read-only access to metrics,
logs, traces, and recent changes. It never changes production while
investigating.

- The system lists candidate causes in order of how strongly the available
  evidence supports them. For each one, it shows the evidence for and
  against it. If a check rules out a cause, it explains why.

- The system uses the results of mitigation actions as evidence. For example,
  recovery after a rollback supports the hypothesis that the deployment
  contributed to the incident. The specific failure mechanism may still
  be unknown.

- An engineer confirms the root cause. If it remains unknown, the postmortem
  records the verified findings and open questions. Only causes confirmed
  by an engineer are recorded as established causes in the team's knowledge
  base.

### Update stakeholders

Stakeholders can see the current status of an incident without asking the
on-call engineer.

- A status view always shows who is affected, what the team is doing,
  and when the next update is due. A recovery estimate appears only when
  the team has a reliable one.
- For messages sent to stakeholders, the system drafts each update from
  the incident record, and an engineer approves it before it is sent.
- Updates are due on a schedule based on severity. The system reminds the
  engineer when the next one is due.
- Updates use plain language. They leave out raw technical detail and
  sensitive data, and they label unconfirmed findings as still under
  investigation.
- Every update sent is part of the incident record.

### Record

The system keeps a complete record of the incident as it happens. It is the
single source for the timeline, the postmortem, and audits.

- It records linked alerts and tickets, impact assessments, severity changes,
  every query the investigation ran and what it returned, hypotheses and
  their evidence, proposed actions, approvals and rejections, executed actions
  and their results, stakeholder updates, and the confirmed root cause.
- Each entry states who or what acted, when, and why. Approvals and
  rejections require a reason.
- The system writes these entries itself; the record does not depend on the
  model's own account. Engineers add only the actions they took outside
  the system.
- Entries cannot be changed or deleted. A correction is added as a new entry
  that references the original.
- Timestamps from different sources are normalized to a single time standard.
- Access to the record and how long it is kept follow the team's configured
  policies.

### Postmortem

When an incident is resolved, the system drafts a postmortem from the
incident record.

- The draft covers the timeline, impact, how service was restored, the root
  cause analysis, and proposed follow-up actions. It shows who approved and
  who executed each action.
- Every statement in the draft traces back to entries in the record. Where
  the record has gaps, the draft marks them for an engineer to fill in
  rather than guessing.
- If the root cause was not confirmed, the draft says so and lists the
  explanations that were ruled out.
- The draft describes what happened and why decisions made sense at the time,
  without assigning blame.
- It points out where runbooks or service profiles were missing or outdated
  during the incident.
- An engineer reviews and edits the draft before it is published. Owners and
  due dates for follow-up actions are set by people.

### Learn

After a postmortem is published, the system turns what the team learned
into knowledge the next investigation can use.

- It proposes updates to runbooks and service profiles: signals that pointed
  to the cause, checks that ruled out other explanations, and actions that
  did or did not work.
- Proposed updates take effect only after a project owner reviews them.
- Each piece of knowledge links to the incidents it came from.
- Future investigations draw on this knowledge and on similar past incidents
  when forming hypotheses.
- When an investigation finds evidence that contradicts existing knowledge,
  the system flags it for the project owner to review.

## What won't we do?（Non-goals）

- **Not a monitoring platform.** It reads metrics, logs, and traces from
  existing systems. It does not collect or store telemetry itself.
- **Not an on-call or paging system.** Schedules and paging stay in
  existing tools.
- **No production change without approval.** Nothing changes production
  unless an authorized responder approves it, and irreversible actions are
  never executed automatically.
- **Not a performance review tool.** The record of who did what exists for
  learning and audit, not for evaluating individuals.
- **No data sent where the team hasn't approved.** The team chooses which
  models run and where its data goes.
- **Not a replacement for engineers.** It supplies evidence and proposals;
  people make the decisions and own the outcome.

## How will we know it works?（Success measures）

### In real incidents

Compared with the team's baseline before adoption:
- Time from alert to a first impact assessment.
- Time from alert to mitigation.
- Time from alert to a root cause supported by evidence.
- Share of incidents resolved without escalating to a senior engineer
  or manager.
- Number of status requests that reach the on-call engineer during
  an incident.
- Time from resolution to a published postmortem, and share of incidents
  that get one.
- Share of investigations where knowledge from past incidents contributed
  to the confirmed cause.

### On the evaluation set

Measured on recorded and simulated incidents with known causes:
- How often the confirmed cause is among the top-ranked candidates.
- How often the system reports insufficient evidence, instead of a wrong
  cause, when the evidence does not support one.
- Accuracy of the impact assessment.

### Always true

- No production change happens without approval.
- Every piece of evidence in a report traces to a query recorded during
  the investigation.
- No data is sent to a destination the team has not approved.

## Open questions

- Should the system open a draft pull request for a proposed long-term fix?
  Engineers would review the changes and decide whether to merge them.
  Deployment would follow the team's normal process.