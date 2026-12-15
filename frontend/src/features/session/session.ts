import type { QueryClient } from '@tanstack/react-query'
import type { ApiClient, RequestOptions, Requester } from '@/api/api-client'
import type { CsrfToken } from '@/api/csrf'
import { RequestError, toRequestError } from '@/api/request-error'
import { decodeUserProfile, type UserProfile } from './profile'

export type SessionState =
  | { status: 'loading' }
  /** No session when the app opened, or after signing out. */
  | { status: 'signed-out' }
  /** There was a session, and the backend no longer accepts it. */
  | { status: 'expired' }
  | { status: 'unavailable'; error: RequestError }
  | { status: 'authenticated'; user: UserProfile }

type SessionDependencies = {
  apiClient: ApiClient
  queryClient: QueryClient
  /** Posts the protected logout form from 002. The browser then leaves the app. */
  submitLogout?: (csrf: CsrfToken) => void
}

/**
 * The signed-in user, and every request made on their behalf.
 *
 * Each session state has its own generation. Ending one aborts its requests, forgets the
 * CSRF token and clears all cached server data. A response that still arrives for an old
 * generation is dropped, so one account's data can never appear in the next.
 */
export class Session implements Requester {
  private state: SessionState = { status: 'loading' }
  private readonly listeners = new Set<() => void>()
  private generation = 0
  private controller = new AbortController()
  private readonly apiClient: ApiClient
  private readonly queryClient: QueryClient
  private readonly submitLogout: (csrf: CsrfToken) => void

  constructor({ apiClient, queryClient, submitLogout }: SessionDependencies) {
    this.apiClient = apiClient
    this.queryClient = queryClient
    this.submitLogout = submitLogout ?? submitLogoutForm
  }

  getState = (): SessionState => this.state

  subscribe = (listener: () => void) => {
    this.listeners.add(listener)
    return () => {
      this.listeners.delete(listener)
    }
  }

  /** Asks the backend who is signed in: when the app opens, and when the user retries. */
  async load(): Promise<void> {
    this.begin({ status: 'loading' })
    const generation = this.generation
    try {
      const user = await this.send('/api/v1/me', { decode: decodeUserProfile }, generation)
      this.setState({ status: 'authenticated', user })
      // A fresh token for this sign-in. If it fails, the first write loads one.
      this.apiClient.refreshCsrfToken().catch(() => {})
    } catch (error) {
      const requestError = toRequestError(error)
      if (requestError.kind === 'cancelled') return
      this.setState(
        requestError.status === 401 ? { status: 'signed-out' } : { status: 'unavailable', error: requestError },
      )
    }
  }

  request<T = void>(path: string, options: RequestOptions<T> = {}): Promise<T> {
    return this.send(path, options, this.generation)
  }

  /**
   * Ends the session here, then posts the logout form. Without a CSRF token nothing
   * happens and the error says so, so the user can try again.
   */
  async logout(): Promise<void> {
    const generation = this.generation
    const csrf = await this.apiClient.getCsrfToken()
    this.ensureCurrent(generation)
    this.begin({ status: 'signed-out' })
    this.submitLogout(csrf)
  }

  private async send<T>(path: string, options: RequestOptions<T>, generation: number): Promise<T> {
    this.ensureCurrent(generation)
    const signal = options.signal ? AbortSignal.any([this.controller.signal, options.signal]) : this.controller.signal
    try {
      const result = await this.apiClient.request(path, { ...options, signal })
      this.ensureCurrent(generation)
      return result
    } catch (error) {
      this.ensureCurrent(generation)
      const requestError = toRequestError(error)
      // Also a 401 while loading the CSRF token for a write.
      if (requestError.status === 401) this.expire(generation)
      throw requestError
    }
  }

  private expire(generation: number) {
    if (generation !== this.generation || this.state.status !== 'authenticated') return
    this.begin({ status: 'expired' })
  }

  private begin(next: SessionState) {
    this.generation += 1
    this.controller.abort()
    this.controller = new AbortController()
    this.apiClient.discardCsrfToken()
    void this.queryClient.cancelQueries()
    this.queryClient.clear()
    this.setState(next)
  }

  private ensureCurrent(generation: number) {
    if (generation !== this.generation) throw new RequestError('cancelled', 'The session ended before the response arrived.')
  }

  private setState(next: SessionState) {
    this.state = next
    for (const listener of this.listeners) listener()
  }
}

function submitLogoutForm(csrf: CsrfToken) {
  const form = document.createElement('form')
  form.method = 'POST'
  form.action = '/logout'
  const field = document.createElement('input')
  field.type = 'hidden'
  field.name = '_csrf'
  field.value = csrf.token
  form.append(field)
  document.body.append(form)
  form.submit()
}
