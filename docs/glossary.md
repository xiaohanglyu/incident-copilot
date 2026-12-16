# Glossary

- **Fault Lab** — An isolated environment where teams can replay simulated
  incidents, test remediation actions, and verify service recovery.
- **Investigation Session** — One AI conversation within an incident.
  Each session has its own model selection, messages, and context summaries.
  The incident owns the evidence, remediation actions, and timeline.
- **Investigation Skill** — A reusable set of instructions that guides the
  AI agent through a specific investigation task.
- **Project** — The access boundary for members, knowledge, and incidents.
  Each incident belongs to one project and may affect zero or more services.
- **Project Owner** — A member who manages a project's metadata, members,
  roles, and operational knowledge. A project can have multiple owners.
- **Global Role** — A role that applies across projects. Admin is the only
  global role in the MVP.
- **Project Role** — A role assigned within one project. Project Owner,
  On-call Engineer, and Stakeholder are project roles.
- **Incident** — Something wrong with a service that a project team manages from
  report to closure. Its status is Open, Investigating, Resolved, Closed or Cancelled.
- **Cancelled** — The final status of an incident that was a false alarm, a duplicate, or
  reported by mistake. It needs no postmortem.
- **Incident Number** — The `INC-XXXX-XXXX-XXXX` name people quote for an incident.
- **Investigator** — The one user who investigates an incident: whoever reported it.
- **Severity** — How bad an incident is, from SEV1 (critical) to SEV4 (little or no
  user impact).
- **Service** — A software component that may be affected by an incident.
- **Service Profile** — A project owner's description of a service, its
  dependencies, and the dashboards and signals used to assess incident impact.
- **Model Provider** — A configured endpoint that serves models, with its
  type and, when it needs one, a key. Admins see whether the key is there,
  never the key itself.
- **Model Registry** — The read-only list of model providers and models,
  loaded from configuration when the backend starts.
- **Model Availability** — Whether a model can be used according to its
  configuration: it and its provider are enabled and no required key is
  missing. It says nothing about whether the provider answers.
- **Project Chat** — A page in an active project where a member sends one
  prompt to an available model and reads the reply. The model sees only that
  prompt: no project data and no earlier messages. Nothing is saved.
- **Model Invocation** — One call to one model: a single request to its
  provider, without retries or fallback, ended by a deadline or by the user.
