# 003 - Incident Input

## Goal

Parse each incident request once and apply validated changes without reading JSON in the service.

## Problems

- Incident creation, detail edits, and status changes pass raw JSON to the service.
- Detail edits validate fields and then parse them again when merging with the stored incident.

## Requirements

- Convert each request into typed values before calling the service.
- Represent whether each editable field was supplied independently of its normalized value.
- Merge only supplied fields with the current incident.
- Keep transition rules, permission checks, and version checks in the business layer.

## Constraints

- Preserve field names, type checks, length limits, normalization, and error responses.
- Reject malformed input before looking up the incident.
- Keep each incident write and its timeline event in the same transaction.

## Acceptance Criteria

- [ ] Incident write services and the validated detail change object accept no raw JSON.
- [ ] Creating an incident still requires a nonblank title, description, and valid severity.
- [ ] A detail edit with only a version is rejected.
- [ ] An omitted field keeps its previous value.
- [ ] Explicit null clears optional text and occurrence time but fails for title, description, or severity.
- [ ] Blank optional text clears the stored value.
- [ ] Null or an empty array clears affected services.
- [ ] Service names are trimmed and deduplicated in first-seen order.
- [ ] Invalid timestamps, unknown fields, and string versions return 400 without a write.
- [ ] A stale version returns 409 without a new event.
- [ ] An accepted edit increments the version once and appends one detail event.
- [ ] Cancel and reopen still require a nonblank reason.
