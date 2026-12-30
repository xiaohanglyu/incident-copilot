# 014 - Test Model Listener Cleanup

## Goal

Keep full-stack test output free of listener warnings caused by the test model provider.

## Problems

- The test model provider pauses before each streamed word. Each pause adds a `close` listener to the response.
- The listener stays after the pause ends. A reply with more than 10 words can trigger `MaxListenersExceededWarning`.
- The repeated warning can hide a real listener leak.

## Requirements

- Remove the `close` listener when a pause ends.
- Clear the timer and end the pause immediately when the caller disconnects.

## Constraints

- Preserve reply content, streaming speed, and recorded request outcomes.
- Do not raise the listener limit or suppress the warning.
- Do not change application code.

## Acceptance Criteria

- [ ] A regression test streams a reply of more than 10 words without a listener warning. The test fails without the fix.
- [ ] A regression test disconnects during a slow reply and verifies that the provider records `hung-up`.
- [ ] The full-stack Playwright suite passes without `MaxListenersExceededWarning`.
