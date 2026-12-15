export type RequestErrorKind =
  /** 401: there is no valid session. 005 decides what the user sees. */
  | 'unauthenticated'
  /** 403: the session may not do this. */
  | 'forbidden'
  /** Any other error status. */
  | 'http'
  /** The request never got an answer. */
  | 'network'
  /** The backend answered, but not with what the contract promises. */
  | 'invalid-response'
  /** No CSRF token, so the write was not sent. */
  | 'csrf-unavailable'
  /** The caller aborted the request. */
  | 'cancelled'

export type FieldError = { field: string; message: string }

/** The backend's error body, from 001. */
export type ApiErrorBody = {
  code: string
  message: string
  requestId?: string
  fieldErrors: FieldError[]
}

type RequestErrorDetails = {
  status?: number
  requestId?: string
  apiError?: ApiErrorBody
}

/** Every failed request ends in one of these, so screens need only one way to show errors. */
export class RequestError extends Error {
  readonly kind: RequestErrorKind
  readonly status?: number
  /** From the error body, or the X-Request-ID header when there is no body. */
  readonly requestId?: string
  readonly apiError?: ApiErrorBody

  constructor(kind: RequestErrorKind, message: string, details: RequestErrorDetails = {}) {
    super(message)
    this.name = 'RequestError'
    this.kind = kind
    this.status = details.status
    this.requestId = details.requestId
    this.apiError = details.apiError
  }

  /** Reads can be tried again. Rejected requests and blocked writes need something to change first. */
  get isRetryable() {
    return this.kind === 'network' || this.kind === 'invalid-response' || (this.status ?? 0) >= 500
  }
}

export function toRequestError(error: unknown): RequestError {
  if (error instanceof RequestError) return error
  return new RequestError('network', 'Something went wrong. Try again.')
}
