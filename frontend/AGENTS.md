# Frontend Guidelines

## Project Structure

- Group feature-specific components, hooks, and API code under `src/features/<feature>/`.
- Keep shared components in `src/components/` independent of individual features.

## Naming

- Use kebab-case for filenames, such as `incident-form.tsx`.
- Use PascalCase for React components and TypeScript types, such as
  `IncidentForm` and `IncidentDraft`.
- Use camelCase for functions, variables, parameters, and props.
- Use UPPER_SNAKE_CASE for fixed limits such as `MAX_TITLE_LENGTH`.
- Start custom hook names with `use` followed by a capital letter.
- Name event callback props after the event, such as `onSubmit`.
- Use plural nouns for collections, such as `affectedServices`.

## TypeScript

- Use strict TypeScript and avoid `any`.
- Use `unknown` for untrusted values and narrow their types before use.

## Components and Hooks

- Support both mobile and desktop layouts.
- Keep transient UI state, such as an unsaved draft, close to the component that owns it.
- Call hooks at the top level of React components or custom hooks.

## Server State and API Requests

- Use TanStack Query for server state.
- Send requests through the shared client in `src/api/api-client.ts`.
- Include the relevant scope, filters, and pagination in list query keys.
  Reuse the helpers in `src/api/queries.ts`.

## Asynchronous State Management

- Account for relevant intermediate states, including loading,
  refreshing, cancellation, failure, and recovery.
- Ensure UI invariants hold throughout asynchronous operations.
- Do not rely on independent requests completing in a specific order.
- Define how local and server state are reconciled when both
  represent the same entity.
- Avoid coupling UI transitions to unrelated requests.

## Logging

- Log key user actions and API request lifecycles at DEBUG level.
- Log important state transitions and unexpected errors.
- Include request IDs when available.
- Avoid logging component renders and frequent UI events.
- Never log credentials, tokens, or sensitive data.
