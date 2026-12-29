# 005 - Model Callability

## Goal

Give project chat and investigations a single way to determine whether a configured model can be called.

## Problems

- Project chat and investigations independently combine configuration availability with provider support.
- Every rule change requires edits in four places.

## Requirements

- Keep the configuration availability check separate from runtime support.
- Define callability in the model service layer using both checks.
- Use that decision for project model lists, chat sends, session views, model selection, and investigation sends.
- Keep the caller's distinction between a submitted model ID and a saved session model ID.

## Constraints

- Do not contact providers to determine callability.
- Preserve the admin catalog and provider connection test behavior.
- Never substitute another model automatically.

## Acceptance Criteria

- [ ] Project chat and investigations use the same callability check.
- [ ] Unit tests cover enabled and disabled models, disabled providers, missing required credentials, and unsupported provider types.
- [ ] A configured but unsupported model retains its admin availability and is absent from the project model list.
- [ ] A callable model appears in the project list and can be selected for a session.
- [ ] An unknown submitted model ID returns 404 `MODEL_NOT_FOUND`.
- [ ] A known but uncallable selection returns 409 `MODEL_UNAVAILABLE`.
- [ ] A session whose saved model disappeared remains readable with `modelAvailable=false`.
- [ ] Sending with that saved model returns 409 `MODEL_UNAVAILABLE` without persisting a turn.
- [ ] Rejected selections and sends make no provider call.
