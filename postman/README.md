# Test with Postman

## Prerequisites

- Install the Postman desktop app and start the [local services and backend](../README.md#run-it-locally).
- Use the local Keycloak accounts `alice` and `bob`. On a fresh database, [sign in as Alice](../docs/deployment.md#verify-the-running-stack) to grant her admin access.

## Setup

1. Open the repository root in **Local View** (Native Git). Select the `Local` environment and verify that `baseUrl` is `http://localhost:8080`.
2. In **Vault**, set `keycloakTestUserPassword` to the value of `KEYCLOAK_TEST_USER_PASSWORD` in `.env`.
   Never save it in Postman requests or environments. The password must exclude `&`, `+`, `%`, and spaces.

## Run Tests

Select a folder in **Incident Copilot** and run it in order with **Collection Runner**.
Each folder signs in automatically. Some checks create or modify local projects, incidents, MCP templates, and MCP connections.

Chat checks send real prompts to the first available model. Start its server before running them.
If no model is available, those checks are skipped.
Tool tests reuse an investigation session and require `calculate` to be enabled.
They skip when no model is available to create the session. They send no prompts.
