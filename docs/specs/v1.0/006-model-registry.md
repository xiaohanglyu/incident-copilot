# 006 - Model Registry

## Background

The registry is read-only and shared across projects. Availability
describes configuration only. Use [Project Chat](007-model-invocation-and-project-chat.md)
to verify a live connection.

## Goal

Admins can inspect configured providers, models, availability, and token
limits on phones and desktops.

## Non-Goals

- Provide no editing or credential controls.
- No hot reload.
- 007 invokes a selected model from Project Chat. 009 stores the
  model ID on the investigation session. 011 records the stable IDs and a
  snapshot of the provider, model name, limits, tokenizer, and actual usage
  for each call. 012 uses the selected model's limits and tokenizer for
  budgeting.

## Requirements

### Functional Requirements

- Both `enabled` flags default to true. Omit `api-key` for a keyless endpoint.
  A declared key resolving to an empty or blank value marks that provider
  unavailable. The backend and other providers remain usable.
- A provider is available when enabled and its credential status is
  `NOT_REQUIRED` or `CONFIGURED`. A model is available when both the model
  and its provider are enabled and no required key is `MISSING`.
- Use the [004 shell](004-frontend-foundation.md) and
  [005 access controls](005-access-management-ui.md). Show **Model Registry**
  only to admins. Provide paginated lists, provider filtering, and detail views.
  Show token limits and tokenizer per model. Explain whether a model is disabled,
  its provider is disabled, or a required key is missing. Include loading,
  empty, and retryable error states.

### Non-Functional Requirements

- Viewing the registry never calls a provider.
- Commit only environment placeholders for keys. Keep local values in the
  ignored `.env` and list variable names in `.env.example`. Inject deployed
  values into the backend environment. Bind each key to its configured endpoint.
- Never serialize the configuration bean. Exclude keys, environment variable
  names, and raw configuration from responses, logs, traces, and error messages.

## Constraints

- Allow an empty provider list and providers with no models. Require nonblank
  identifiers, names, provider types, model display names, and tokenizer IDs.
  Provider IDs must be unique. Model IDs must be unique across all providers.
- Keep IDs stable across deployments. A model's `name` is the identifier
  sent to its provider. Different providers may use the same model name.
  Never reuse a retired ID for a different model.
- Require an absolute base URL with a host and no embedded credentials,
  query, or fragment. Use HTTPS for credentialed endpoints. Allow HTTP
  for keyless local endpoints.
- Validate integer limits in tokens. Require
  `1 <= max-output-tokens <= context-window`. Reject invalid definitions
  at startup with the field path and reason. Never log secret values.
- Removing a configuration must preserve historical records. Never silently
  substitute another model.

## Proposed Design

**Configuration**

Keep provider and model definitions in `backend/src/main/resources/models.yml`.
Import `classpath:models.yml` from [application.yml](../../../backend/src/main/resources/application.yml)
alongside the existing environment file import. Preserve the
[local profile](../../../backend/src/main/resources/application-local.yml)
that reads the repository-root `.env`.

Example configuration with illustrative identifiers and limits

```yaml
incident-copilot:
  ai:
    providers:
      - id: primary
        name: Primary
        type: OPENAI_COMPATIBLE
        base-url: https://models.example.com/v1
        api-key: ${MODEL_API_KEY_PRIMARY:}
        enabled: true
        models:
          - id: primary-chat
            name: example-chat
            display-name: Example Chat
            context-window: 131072
            max-output-tokens: 8192
            tokenizer: example-tokenizer
            enabled: true
```

- At startup, bind `incident-copilot.ai` to a validated `ModelProperties`
  bean with `@ConfigurationProperties`. A singleton `ModelRegistry` reads
  the immutable configuration in memory. No per-request file reads, Spring
  Cache, Redis cache, database tables, or migrations are needed for the registry.
- Apply changes by restarting each instance with the updated configuration.
  Rebuild the application when changing the packaged YAML.

**Read-only API**

Require [MANAGE_MODEL_CONFIGURATION](003-access-management.md#32-permission-matrix)
on every request. Use the existing session. Prefix routes with `/api/v1`.

| GET path | Result |
|---|---|
| `/model-providers` | Provider page |
| `/model-providers/{providerId}` | Provider details |
| `/models` | Model page, optionally filtered by `providerId` |
| `/models/{modelId}` | Model details |

Return 200 with dedicated response DTOs.

- Providers expose `id`, `name`, `type`, `enabled`, `credentialStatus`, and `available`.
- Models expose `id`, `providerId`, `name`, `displayName`, `contextWindow`,
  `maxOutputTokens`, `tokenizer`, `enabled`, and `available`.
- Include disabled entries. Filter before paging, sort by ID ascending,
  and follow [003 pagination](003-access-management.md#61-lists) with
  zero-based pages, default size 10, and maximum size 100.

## Failure Handling

Check permission before exposing resource existence. Return
[ApiError](001-backend-foundation.md) for API errors.

| Scenario | Expected Behavior |
| -------- | ----------------- |
| Invalid configuration | Reject at startup with the field path and reason. Never log secret values. |
| Declared key resolves to an empty or blank value | Mark that provider unavailable. Keep the backend and other providers usable. |
| Invalid pagination | 400 |
| Missing session | 401 |
| Insufficient permission | 403 |
| Unknown detail ID | 404 |

## Acceptance Criteria

- [ ] Empty configuration starts successfully and shows an empty registry.
- [ ] Multiple providers can expose the same model name with distinct IDs
      and limits. Duplicate IDs, invalid URLs, and invalid token bounds fail
      startup safely. Equal positive limits pass.
- [ ] Disabled providers, disabled models, keyless endpoints, and missing
      keys produce the documented availability without any provider requests.
- [ ] A configuration change appears after restart. Repeated reads use the
      same in-memory registry without rereading YAML.
- [ ] Admins can filter, page, and inspect models on all
      [004 viewports](004-frontend-foundation.md#responsive-behavior).
- [ ] Anonymous and non-admin requests fail even for direct detail URLs.
      A synthetic key never appears in output, logs, or validation errors.

Follow the [testing guide](../../testing.md). Cover binding and validation
with Spring context tests, availability with unit tests, and access and
pagination with API integration tests and shared Postman checks. Use Vitest
and controlled Playwright for UI states and live Playwright for admin and
non-admin access. No live model credentials are required.

## Open Questions

None recorded.

## References

- **Draft** · [Phase 1 — Model Foundation](overview.md#7-features)
