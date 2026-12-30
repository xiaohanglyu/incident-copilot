# Glossary

- **Agent Loop** — The sequence of model decisions and tool calls used to answer one investigation question.
- **AI Retrieval** — A setting on knowledge bases and documents. Both must be enabled for a current publication to inform new AI searches.
- **Cancelled** — The final status of a false alarm, duplicate, or mistaken report.
  A cancelled incident needs no postmortem.
- **Document** — A project knowledge item maintained in one knowledge base, with a stable identity across publications.
- **Document Chunk** — A passage of one published document version with a stable location in the source text.
- **Document Draft** — The editable working copy visible only to document managers.
- **Document Version** — An immutable publication of a document's content, metadata, and any original file reference.
- **Fault Lab** — An isolated environment where teams can replay simulated incidents, test
  remediation actions, and verify service recovery.
- **Global Role** — A role that applies across projects. Admin is the only global role in
  the MVP.
- **Global Skill** — A reusable procedure managed by admins and available to projects through explicit version references.
- **Incident** — A reported service problem that a project team tracks through resolution,
  closure, or cancellation.
- **Incident Memory** — Findings the investigator has confirmed for reuse across
  conversations about the same incident, with links to their sources.
- **Incident Number** — A reference such as `INC-XXXX-XXXX-XXXX` that identifies an incident
  across projects in the same database.
- **Investigation Session** — A conversation with AI about an incident, with its own model
  selection, message history, and context summaries.
- **Investigation Skill** — A reusable set of instructions that guides the AI agent
  through a specific investigation task.
- **Investigator** — The person who reported the incident and is responsible for
  investigating it.
- **Knowledge Base** — A named collection of documents within one project.
- **Knowledge Retrieval** — Finding authorized passages from current project publications for an investigation.
- **MCP Connection** — A project's named configuration for accessing an MCP server with its own credentials and tool settings.
- **MCP Template** — A global definition of the connection settings a project can supply for an MCP server.
- **Model Availability** — A model is available when both the model and its provider are
  enabled and any required key is present. Availability does not guarantee a response.
- **Model Callability** — A model is callable when it is available and the backend supports
  its provider type. Callability does not guarantee a response.
- **Model Invocation** — A single request to a model provider for a reply from one
  selected model.
- **Model Provider** — A service that hosts one or more AI models and responds to prompts.
- **Model Registry** — The read-only catalog of configured providers and models.
- **Project** — The access boundary for members, knowledge, and incidents. Each incident
  belongs to one project and may affect zero or more services.
- **Project Chat** — A one-off conversation in an active project. The model receives only
  the current prompt, and the conversation is not saved.
- **Project Owner** — A member who manages a project's metadata, members, roles, and
  operational knowledge. A project can have multiple owners.
- **Project Role** — A role assigned within one project. Project Owner, On-call Engineer,
  and Stakeholder are project roles.
- **Project Skill** — An investigation skill scoped to one project. It combines ordered global skill versions, local instructions, or both.
- **Service** — A software component that may be affected by an incident.
- **Service Profile** — A project owner's description of a service, its dependencies, and
  the dashboards and signals used to assess incident impact.
- **Severity** — The degree of incident impact, from SEV1 (critical) to SEV4 (little or no
  user impact).
- **Tool** — An operation the agent can request during an investigation.
- **Tool Execution** — One attempt to run a tool in an investigation session.
- **Tool Registry** — The catalog of tools, their inputs, required permissions, and risk levels.
