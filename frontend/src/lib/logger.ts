/**
 * Plain values only, so a request or response body, a draft or a whole object cannot be
 * logged by mistake. Never pass credentials, personal details, raw URLs or chat content.
 */
export type LogFields = Record<string, string | number | boolean | undefined>

/** A step worth tracing, such as a user action or a request outcome. Hidden by default in browsers. */
export function logDebug(event: string, fields: LogFields = {}) {
  console.debug(event, withoutEmpty(fields))
}

/** Something that should not happen, logged once where the outcome is known. */
export function logError(event: string, fields: LogFields = {}) {
  console.error(event, withoutEmpty(fields))
}

function withoutEmpty(fields: LogFields) {
  return Object.fromEntries(Object.entries(fields).filter(([, value]) => value !== undefined))
}
