import { toRequestError } from '@/api/request-error'

/** What the 003 error codes mean to the person who just tried something. */
const messages: Record<string, string> = {
  SELF_MODIFICATION_NOT_ALLOWED: 'You cannot change your own roles, status or membership. Ask another admin or owner.',
  LAST_ACTIVE_ADMIN: 'At least one active admin must remain. Make someone else an admin first.',
  LAST_ACTIVE_PROJECT_OWNER:
    'An active project needs at least one active owner. Appoint another owner first, or disable the project.',
  USER_NOT_FOUND:
    'No account matches. Check the email or user ID. The person must sign in to Incident Copilot once before they can be added.',
  USER_DISABLED: 'This account is disabled. An admin must enable it first.',
  AMBIGUOUS_EMAIL: "Several accounts use this email. Ask the person for their user ID and enter it instead.",
  ALREADY_PROJECT_MEMBER: 'This person is already a member. Change their roles from the members list instead.',
  PROJECT_NAME_ALREADY_EXISTS: 'Another project already uses this name.',
  PROJECT_NOT_FOUND: 'This project no longer exists.',
  FORBIDDEN: 'You no longer have permission to do this. Your access may have changed.',
}

/** A message for a failed request: ours for known codes, the backend's otherwise. */
export function describeError(error: unknown): string {
  const requestError = toRequestError(error)
  const code = requestError.apiError?.code
  if (code && messages[code]) return messages[code]
  if (requestError.kind === 'forbidden') return messages.FORBIDDEN!
  return requestError.message
}

export function errorCode(error: unknown): string | undefined {
  return toRequestError(error).apiError?.code
}
