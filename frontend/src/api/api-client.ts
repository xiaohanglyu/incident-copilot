import { invalidResponse, type Decoder } from './decoders'
import { decodeCsrfToken, type CsrfToken } from './csrf'
import { RequestError, toRequestError, type ApiErrorBody, type FieldError } from './request-error'

export type HttpMethod = 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE'

/** Anything that sends requests the way {@link ApiClient} does, such as a session wrapping it. */
export type Requester = {
  request<T = void>(path: string, options?: RequestOptions<T>): Promise<T>
}

export type RequestOptions<T> = {
  method?: HttpMethod
  body?: unknown
  signal?: AbortSignal
  /** Checks a JSON body. Leave it out when the response has no body to read. */
  decode?: Decoder<T>
}

/** A request whose successful response the caller reads itself, such as a stream. */
export type OpenOptions = {
  method?: HttpMethod
  body?: unknown
  signal?: AbortSignal
  /** The media type to ask for. Errors still come back as JSON. */
  accept: string
}

const CSRF_PATH = '/api/v1/csrf'

/**
 * Same-origin requests with the browser's session cookie. Writes carry the CSRF token
 * from 002, loaded on first use. Failures become a {@link RequestError}; nothing here
 * retries, redirects, or changes what the user sees.
 */
export class ApiClient {
  private readonly fetch: typeof fetch
  private csrfToken: Promise<CsrfToken> | null = null

  constructor(fetchImplementation?: typeof fetch) {
    this.fetch = fetchImplementation ?? ((input, init) => globalThis.fetch(input, init))
  }

  async request<T = void>(path: string, options: RequestOptions<T> = {}): Promise<T> {
    const { method, body, signal, decode } = options
    const response = await this.open(path, { method, body, signal, accept: 'application/json' })
    if (response.status === 204 || !decode) return undefined as T

    let json: unknown
    try {
      json = await response.json()
    } catch {
      throw invalidResponse('not JSON')
    }
    return decode(json)
  }

  /**
   * Sends a request the way {@link request} does and returns the successful response
   * without reading its body. A failure still becomes a {@link RequestError}.
   */
  async open(path: string, options: OpenOptions): Promise<Response> {
    const { method = 'GET', body, signal, accept } = options
    const headers: Record<string, string> = { Accept: accept }
    if (method !== 'GET') {
      const csrf = await this.getCsrfToken()
      headers[csrf.headerName] = csrf.token
    }
    if (body !== undefined) headers['Content-Type'] = 'application/json'

    const response = await this.send(path, {
      method,
      headers,
      body: body === undefined ? undefined : JSON.stringify(body),
      signal,
    })
    if (!response.ok) throw await readError(response)
    return response
  }

  /** The current token, loaded first if there is none. For the logout form. */
  getCsrfToken(): Promise<CsrfToken> {
    if (this.csrfToken) return this.csrfToken
    const pending = this.loadCsrfToken()
    this.csrfToken = pending
    // A failed load is not kept, so the next write tries again.
    pending.catch(() => {
      if (this.csrfToken === pending) this.csrfToken = null
    })
    return pending
  }

  /** Loads a new token, for example after sign-in. */
  refreshCsrfToken(): Promise<CsrfToken> {
    this.csrfToken = null
    return this.getCsrfToken()
  }

  /** Forgets the token, for example on sign-out. The next write loads a new one. */
  discardCsrfToken() {
    this.csrfToken = null
  }

  private async loadCsrfToken(): Promise<CsrfToken> {
    try {
      return await this.request(CSRF_PATH, { decode: decodeCsrfToken })
    } catch (error) {
      const cause = toRequestError(error)
      throw new RequestError('csrf-unavailable', 'Could not prepare a secure request, so nothing was sent.', {
        status: cause.status,
        requestId: cause.requestId,
        apiError: cause.apiError,
      })
    }
  }

  private async send(path: string, init: RequestInit): Promise<Response> {
    try {
      return await this.fetch(path, { ...init, credentials: 'same-origin' })
    } catch {
      if (init.signal?.aborted) throw new RequestError('cancelled', 'The request was cancelled.')
      throw new RequestError('network', 'Could not reach Incident Copilot. Check your connection and try again.')
    }
  }
}

async function readError(response: Response): Promise<RequestError> {
  const apiError = await readApiError(response)
  const requestId = apiError?.requestId ?? response.headers.get('X-Request-ID') ?? undefined
  const details = { status: response.status, requestId, apiError }
  const message = apiError?.message ?? defaultMessage(response.status)
  if (response.status === 401) return new RequestError('unauthenticated', message, details)
  if (response.status === 403) return new RequestError('forbidden', message, details)
  return new RequestError('http', message, details)
}

async function readApiError(response: Response): Promise<ApiErrorBody | undefined> {
  let body: unknown
  try {
    body = await response.json()
  } catch {
    return undefined
  }
  if (typeof body !== 'object' || body === null) return undefined
  const { code, message, requestId, fieldErrors } = body as Record<string, unknown>
  if (typeof code !== 'string' || typeof message !== 'string') return undefined
  return {
    code,
    message,
    requestId: typeof requestId === 'string' ? requestId : undefined,
    fieldErrors: Array.isArray(fieldErrors) ? fieldErrors.filter(isFieldError) : [],
  }
}

function isFieldError(value: unknown): value is FieldError {
  if (typeof value !== 'object' || value === null) return false
  const { field, message } = value as Record<string, unknown>
  return typeof field === 'string' && typeof message === 'string'
}

function defaultMessage(status: number) {
  if (status === 401) return 'You need to sign in.'
  if (status === 403) return 'You do not have permission to do this.'
  if (status === 404) return 'This item was not found.'
  if (status >= 500) return 'Incident Copilot is having trouble right now. Try again.'
  return 'The request could not be completed.'
}
