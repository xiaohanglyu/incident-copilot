# 013 - Investigation Session Refresh

## Goal

Keep investigation sessions usable while independent reads are slow, fail, or return a pending reply.

## Problems

- Creating, renaming, or changing the model of a session waits for unrelated reads. A slow history request can delay opening a new chat or closing an editor.
- An initial session list failure looks like an empty list and offers no retry.
- A saved pending reply can keep Send disabled after the server finishes because the workspace offers no way to refresh that reply in place.

## Requirements

- Open a newly created session as soon as creation succeeds.
- Apply the confirmed title, model, and session version without waiting for unrelated reads.
- Refresh affected cached data without letting older responses overwrite confirmed edits.
- Distinguish session list loading, refresh, failure, and successful empty results.
- Offer a retry for recoverable list failures while keeping an authorized open conversation usable.
- Allow a saved pending reply to be refreshed to its terminal state without reloading the page.

## Constraints

- Refresh the session list after an uncertain creation outcome without repeating the write.
- Keep Send disabled while the server reports a pending reply.
- Recheck write eligibility before enabling Send.
- Preserve access restrictions when refreshing cached data.

## Acceptance Criteria

- [ ] A delayed history request for the previous session does not delay opening a newly created chat.
- [ ] A confirmed rename closes the editor while the session list is still refreshing.
- [ ] A stale response arriving after a model change cannot restore the previous model or version.
- [ ] An initial list failure shows a retry action instead of an empty result.
- [ ] A failed list refresh leaves the authorized conversation readable and a successful retry restores the selector.
- [ ] A session opened with a pending reply can display its saved completion, failure, or interruption without another Send.
- [ ] An expired reply releases the composer after refresh only if the investigator can still send.
