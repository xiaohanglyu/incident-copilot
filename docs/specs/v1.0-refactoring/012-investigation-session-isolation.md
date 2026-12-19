# 012 - Investigation Session Isolation

## Goal

Keep drafts, errors, and replies associated with the investigation session that owns them.

## Problems

- Loading an uncached session clears the previous session ID before the workspace can detect the switch. The new session can inherit the previous draft and error.
- The chat selector and New Chat remain available during a non-streamed Send. A late response can clear another session's draft or display an error there.

## Requirements

- Isolate draft state across session changes, including when the next session is still loading.
- Block the chat selector and New Chat while a streamed or non-streamed reply is active.
- Ignore late callbacks for a different session when updating the visible conversation.
- Treat the first Send creating the default session as a continuation of the same conversation.

## Constraints

- Preserve the draft on a failed Send.
- Never resend a prompt automatically.
- Preserve Stop for streamed replies.

## Acceptance Criteria

- [ ] A regression test types a draft in A, delays loading B, and verifies that B opens with an empty composer.
- [ ] An error from A does not appear when opening a cached session B.
- [ ] Both chat controls remain disabled until a non-streamed Send finishes.
- [ ] Both chat controls remain disabled during streaming and become available after Stop completes.
- [ ] A regression test delays a non-streamed Send in A, navigates directly to B, and verifies that A's success cannot erase a new draft in B.
- [ ] A late failure in A leaves B's draft and error state unchanged.
- [ ] A timeout after the first Send creates the default session leaves the original draft available for retry.
