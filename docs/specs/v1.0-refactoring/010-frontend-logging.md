# 010 - Frontend Logging

## Goal

Make it possible to trace a user action through the frontend to its request outcome.

## Problems

- The shared API client extracts request IDs but does not log request lifecycles.
- Key user actions, state changes, and unexpected failures lack consistent diagnostic logs.

## Requirements

- Record request starts and outcomes at DEBUG through the shared API client.
- Include the operation, HTTP method, and response status when available.
- Include the request ID when the server supplies one.
- Distinguish cancellation from failure.
- Record key actions such as incident creation, status transitions, Send, and Stop at DEBUG.
- Record important state changes and unexpected errors once at the layer that knows the outcome.

## Constraints

- Never log credentials, tokens, personal details, raw URLs, request or response bodies, or chat content.
- Avoid logging renders, keystrokes, and individual stream events.
- Preserve existing cancellation, error handling, and retry behavior.

## Acceptance Criteria

- [ ] Captured DEBUG logs show a successful incident action and its request start and completion.
- [ ] A failed request includes the request ID from the error body or response header when available.
- [ ] A network failure without a response produces one failure outcome.
- [ ] An HTTP 200 response that opens a stream produces no reply completion log until the client receives `done`.
- [ ] A stream that emits `error` or ends without a terminal event records no successful reply.
- [ ] Stopping a streamed reply records cancellation without an unexpected error.
- [ ] Log capture tests find no distinctive private input values in success or failure logs.
