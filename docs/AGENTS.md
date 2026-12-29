# Documentation Guidelines

## General Writing Rules

- Use short, direct sentences.
- State each rule once.
- Match the existing writing style, formatting, terminology, and level of detail of the surrounding content.
- Do not include unnecessary implementation details.

## Documentation Updates

Paths are relative to the repository root. Update only the affected sections.

| Document | Review when |
|---|---|
| `README.md` (repository root) | Setup, configuration, commands, or usage changes. |
| `postman/README.md` | Postman prerequisites, configuration, or execution steps change. |
| `docs/product.md` | Product scope or core capabilities change. **Approval required.** |
| `docs/architecture.md` | Service boundaries, technology choices, or component interactions change. |
| `docs/database.md` | Schema, storage, or database conventions change. |
| `docs/deployment.md` | Deployment dependencies, environment variables, or operational procedures change. |
| `docs/testing.md` | Test strategies, tools, environments, or commands change. |
| `docs/glossary.md` | Domain terms are introduced, renamed, or redefined. |
| `docs/specs/<version>/overview.md` | Feature scope or implementation status changes. |

## `README.md` (repository root)

| Section | Content |
|---|---|
| Overview | Project purpose and core capabilities in a short introduction. |
| Prerequisites | Required tools and versions. |
| Run it locally | Minimum steps to configure, start, verify, and stop the application. |
| Documentation | Links to detailed guides. |
| License | Project license. |

- Link to setup details and API references instead of reproducing them.
- Do not add a section per feature or describe internal implementation details.

## `postman/README.md`

| Section | Content |
|---|---|
| Prerequisites | Required tools, services, and test accounts. |
| Setup | Local View, environment selection, and Vault configuration. |
| Run Tests | Collection Runner instructions, model dependencies, and conditions that skip checks. |

- Do not include folder inventories, case numbers, counts, or script internals.

## `docs/product.md`

Before any edit, including wording or formatting changes, describe the proposed change and wait for explicit user approval.

| Section | Content |
|---|---|
| Which problems are we solving? | User problems and their impact. |
| Who are we solving this for? | User roles, needs, and responsibilities. |
| How do we solve it? | Core workflows and outcomes from the user's perspective. |
| What won't we do? | Explicit product boundaries. |
| How will we know it works? | Measurable outcomes and success criteria. |
| Open questions | Unresolved product decisions. |

- Keep individual feature requirements, technical designs, and API contracts in feature specs.

## `docs/architecture.md`

| Section | Content |
|---|---|
| Repository layout | Paths and responsibilities of major directories and shared files. |
| Backend packages | Domain packages and their responsibilities. |
| Frontend structure | Feature modules and shared components. |
| Technology choices | One sentence per technology explaining why the project uses it. |
| Component interactions | Diagrams showing how major components communicate. |

- Use tables for responsibilities and technology choices.
- Exclude class inventories, setup instructions, and release plans.

## `docs/database.md`

Follow this document structure:

| Section | Content |
|---|---|
| Storage | Database engines, versions, and storage responsibilities. |
| Design Conventions | Shared rules for schema design. |
| Data Model | ER diagram and table summaries. |
| Schema Changes | Migration and verification procedures. |

- Keep sections in the specified order.
- Do not add sections without approval.
- Describe the current schema. Do not maintain a migration changelog.
- Keep each table's purpose to one sentence.
- Document only non-obvious constraints and design decisions.
- Do not repeat information across sections.

## `docs/deployment.md`

| Section | Content |
|---|---|
| Local development | Prerequisites, configuration, and startup commands. |
| Verify the running stack | Health checks and expected results. |
| Troubleshooting | Symptoms, causes, and fixes. |
| Automated tests and CI | Environment setup for automated runs. Link to `docs/testing.md` for test commands. |
| Preparing a deployment | Required configuration and deployment checks. |

- State the working directory and list commands in execution order.
- Use tables for environment variables and troubleshooting.
- Exclude historical upgrades and feature development procedures.

## `docs/testing.md`

| Section | Content |
|---|---|
| General rules | Principles shared across test suites. |
| Backend | When to use each backend test type, tools, and conventions. |
| Frontend | When to use each frontend test type, tools, and conventions. |
| Full-stack E2E | Environment, dependencies, and integration requirements. |
| Running tests | Prerequisites and commands for each suite. |
| Continuous integration | Automated checks and when they run. |

- Keep feature-specific scenarios in feature specs.
- Do not list individual test cases or test classes.

## `docs/glossary.md`

- Use the format `- **Term** — Definition.`
- Define one domain concept per entry in one or two sentences.
- Sort entries alphabetically.
- Use the same spelling and capitalization across documents.
- Exclude implementation details and standard technical terms.

## `docs/specs/**/*.md`

- Follow [Writing Specs](specs/spec.md).
- Mark a spec Done in `overview.md` only after all acceptance criteria pass, in the same change as the code. Change only the status.
