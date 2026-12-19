# 011 - List Query Keys

## Goal

Make list queries share one definition of which requests can reuse cached results.

## Problems

- Feature modules build paginated list keys independently of the shared helpers.
- The shared helpers and feature keys use different prefixes for invalidation.

## Requirements

- Reuse the list helpers in `src/api/queries.ts` for paginated feature lists.
- Let feature modules define the resource and its user and project scope.
- Share filter and pagination normalization between cache keys and requests.
- Keep scoped invalidation available across filters and pages of the same list.

## Constraints

- Preserve existing API parameters, page sizes, and sort order.
- Keep user and project caches isolated.
- Preserve infinite query pagination for investigation messages.

## Acceptance Criteria

- [ ] Paginated feature lists use shared key construction in production code.
- [ ] Equivalent filters in different orders reuse one cache entry.
- [ ] For single-page queries, changing a filter, page, or page size selects a distinct cache entry.
- [ ] Loading older investigation messages adds pages to the same infinite query cache entry for that session and page size.
- [ ] The same list under another user or project cannot reuse the original result.
- [ ] A membership change invalidates all member pages for the affected project without invalidating another project's members.
