# 006-001 - Provider Connection Test

## Goal

Admins can check on demand whether the backend can reach a provider and
whether the provider lists each configured model.

## Requirements

- Add **Test connection** to the [006 registry](006-model-registry.md) provider
  and model details pages. Both test the provider.
- Send one [GET `{base-url}/models`](https://platform.openai.com/docs/api-reference/models/list)
  request with the configured key, if any.
- Disable the button and show progress during the test.
- Show the outcome, check time, duration, explanation, and suggested next step.
- Show listing status for every configured model on the provider page and
  only the current model on its page.
- Announce results to screen readers and keep them until navigation or reload.
- Support all [004 viewports](004-frontend-foundation.md#responsive-behavior).
- If a network error prevents loading the result, show a retryable error and enable the button.
- Explain beside the availability badge that it reflects configuration only.
  Badge wording remains open ("Available" or "Configured").

**API**

| Request | Body | Result |
| --- | --- | --- |
| `POST /api/v1/model-providers/{providerId}/connection-tests` | None | 200 with the test result, including provider failures |

```json
{
  "providerId": "local-llama",
  "outcome": "CONNECTED",
  "checkedAt": "2026-12-16T21:40:00Z",
  "durationMs": 182,
  "models": [
    { "modelId": "local-gemma-4-26b", "listed": true }
  ]
}
```

`models` covers every configured model of the provider, sorted by ID.
`listed` is null unless the outcome is `CONNECTED`.

| Outcome | Meaning |
|---|---|
| `CONNECTED` | The provider answered 2xx with a model list. |
| `TIMEOUT` | No connection or answer within the timeout. |
| `UNREACHABLE` | The host could not be resolved, or the connection was refused or reset. |
| `AUTHENTICATION_FAILED` | The provider answered 401 or 403. |
| `PROVIDER_ERROR` | Any other answer, a redirect, or a body that is not a model list. |

## Constraints

Check `MANAGE_MODEL_CONFIGURATION` before revealing whether a provider exists.
Return [ApiError](001-backend-foundation.md) without contacting the provider
when a check fails.

| Condition | Response |
| --- | --- |
| Missing session | 401 |
| Missing or invalid CSRF token | 403 |
| Missing permission | 403 |
| Unknown provider ID | 404 `MODEL_PROVIDER_NOT_FOUND` |
| Disabled provider or missing required key | 409 `MODEL_PROVIDER_UNAVAILABLE` |
| Type other than `OPENAI_COMPATIBLE` | 409 `CONNECTION_TEST_NOT_SUPPORTED` |

- Run only on demand. Exclude scheduling and rate limiting.
- Send no prompts and consume no tokens.
- Do not persist results or share them with other users.
- Leave configuration, `available`, and other users’ views unchanged.
- Limit each test to `incident-copilot.ai.connection-test.timeout`
  (`MODEL_CONNECTION_TEST_TIMEOUT`, default `10s`, must be positive).
- Do not follow redirects.
- Read at most 1 MiB of the response body.
- Match configured model names exactly against provider model IDs.
- Log one line per test with provider ID, outcome, duration, and exception class.
- Keep addresses out of HTTP client thread names.
- Exclude base URLs, keys, request headers, and provider response bodies
  from responses, logs, and traces.
- Use the existing registry pages and layout.

## Acceptance Criteria

- [ ] A reachable provider returns `CONNECTED` and marks each configured
      model as listed or not listed.
- [ ] A provider that never answers returns `TIMEOUT` within the configured
      timeout plus one second.
- [ ] A refused connection returns `UNREACHABLE`.
- [ ] 401 and 403 answers return `AUTHENTICATION_FAILED`.
- [ ] A 500 answer, a redirect, an oversized body, and a body that is not a
      model list each return `PROVIDER_ERROR`.
- [ ] The test sends the configured key, and the key never appears in the
      response, logs, or errors.
- [ ] The base URL never appears in the response or logs.
- [ ] Disabled providers and providers with a missing key return 409 and
      receive no request.
- [ ] Anonymous, non-admin, and CSRF-less requests fail and send no request.
- [ ] Testing never changes `available` in registry responses.
- [ ] Admins can run a test and read its result on the provider and model
      pages on all 004 viewports.

Follow the [testing guide](../../testing.md). Cover outcome mapping with
unit tests and a local stub HTTP server. Cover access and errors with API
integration tests and shared Postman checks. Use Vitest and controlled
Playwright for UI states, and live Playwright against the live test
provider. No real model is required.
