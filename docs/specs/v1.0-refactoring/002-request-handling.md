# 002 - Request Handling

## Goal

Give backend list services typed pagination and filter inputs independent of HTTP query parameters.

## Problems

- Services in access, model, chat, incident, investigation, and tool parse raw query maps.
- Callers must know HTTP parameter names even when they already have typed values.

## Requirements

- Parse pagination at the HTTP boundary using the shared `PageQuery` rules.
- Keep each endpoint's allowed filter names with its request parsing logic.
- Pass typed filters to services for user search, incident search, and model provider selection.
- Keep visibility checks, filtering, ordering, and paging in their existing business or data access layers.

## Constraints

- Preserve validation order relative to authorization and resource lookups.
- Keep the existing error codes, messages, page metadata, and sort order.
- Leave request bodies and persistence queries unchanged.

## Acceptance Criteria

- [ ] No list service accepts a raw query parameter map or calls `PageQuery.from`.
- [ ] An omitted page and size select page 0 with 10 items per page.
- [ ] Sizes 1 and 100 are accepted.
- [ ] Negative pages, sizes outside 1–100, noninteger pagination values, and unknown parameters return 400 for authorized requests to existing resources.
- [ ] User search still supports filters and sorting together.
- [ ] Incident filters still combine with AND before pagination.
- [ ] A blank model `providerId` returns 400.
- [ ] A page past the last match has empty content and retains the filtered totals.
- [ ] Tests cover an invalid query combined with a missing project and with insufficient access.
