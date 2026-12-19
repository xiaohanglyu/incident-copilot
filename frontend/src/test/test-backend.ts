import { vi } from 'vitest'
import type { Grants } from '@/features/access/grants'
import type { UserProfile } from '@/features/session/profile'

export type TestRequest = {
  method: string
  path: string
  search: URLSearchParams
  body: unknown
  headers: Record<string, string>
  signal?: AbortSignal
}
type Handler = (request: TestRequest) => Response | Promise<Response>

export function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json', 'X-Request-ID': 'test-request-id' },
  })
}

export function apiError(status: number, code: string, message = code) {
  return json({ code, message, requestId: `req-${code}` }, status)
}

export function page<T>(items: T[], search: URLSearchParams) {
  const pageNumber = Number(search.get('page') ?? 0)
  const size = Number(search.get('size') ?? 10)
  return json({
    content: items.slice(pageNumber * size, (pageNumber + 1) * size),
    page: pageNumber,
    size,
    totalElements: items.length,
    totalPages: Math.ceil(items.length / size),
  })
}

export const alice: UserProfile = { id: '11111111-1111-4111-8111-111111111111', displayName: 'Alice Chen', email: 'alice@example.com' }

export const noGrants: Grants = { roles: [], permissions: [] }

export function ownerOf(projectId: string): Grants {
  return {
    roles: [{ role: 'PROJECT_OWNER', projectId }],
    permissions: ['VIEW_PROJECT', 'MANAGE_PROJECT_METADATA', 'MANAGE_PROJECT_MEMBERS'].map((permission) => ({
      permission,
      scope: 'PROJECT',
      projectId,
    })),
  }
}

export const adminGrants: Grants = {
  roles: [{ role: 'ADMIN', projectId: null }],
  permissions: [
    'MANAGE_USERS_AND_ROLES',
    'MANAGE_PROJECTS',
    'VIEW_PROJECT',
    'MANAGE_PROJECT_METADATA',
    'MANAGE_PROJECT_MEMBERS',
    'MANAGE_MODEL_CONFIGURATION',
  ].map(
    (permission) => ({ permission, scope: 'ALL', projectId: null }),
  ),
}

/**
 * A fetch that answers like the backend: the signed-in user, their grants and a CSRF
 * token by default, and anything else from the given handlers, keyed "METHOD /path".
 */
export function testBackend({
  user = alice,
  grants = noGrants,
  handlers = {},
}: { user?: UserProfile | null; grants?: Grants; handlers?: Record<string, Handler> } = {}) {
  const defaults: Record<string, Handler> = {
    'GET /api/v1/me': () => (user ? json(user) : apiError(401, 'UNAUTHENTICATED')),
    'GET /api/v1/me/roles': ({ search }) => page(grants.roles, search),
    'GET /api/v1/me/permissions': ({ search }) => page(grants.permissions, search),
    'GET /api/v1/csrf': () => json({ headerName: 'X-CSRF-TOKEN', token: 'csrf-token' }),
  }
  const all = { ...defaults, ...handlers }
  const fetch = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = new URL(String(input), 'http://localhost')
    const method = init?.method ?? 'GET'
    const handler = all[`${method} ${url.pathname}`]
    if (!handler) return apiError(404, 'NOT_FOUND', `No test handler for ${method} ${url.pathname}`)
    if (init?.signal?.aborted) throw new DOMException('Aborted', 'AbortError')
    return handler({
      method,
      path: url.pathname,
      search: url.searchParams,
      body: typeof init?.body === 'string' ? JSON.parse(init.body) : undefined,
      headers: (init?.headers ?? {}) as Record<string, string>,
      signal: init?.signal ?? undefined,
    })
  })
  const calls = (method: string, path: string) =>
    fetch.mock.calls.filter(([input, init]) => (init?.method ?? 'GET') === method && new URL(String(input), 'http://localhost').pathname === path)
  return { fetch: fetch as unknown as typeof globalThis.fetch, mock: fetch, calls }
}

/**
 * A `text/event-stream` response the test writes as it goes. Aborting the request fails
 * the body, as a browser does.
 */
export function eventStream(signal?: AbortSignal, headers: Record<string, string> = {}) {
  let controller!: ReadableStreamDefaultController<Uint8Array>
  let isClosed = false
  const body = new ReadableStream<Uint8Array>({
    start(start) {
      controller = start
    },
    cancel() {
      isClosed = true
    },
  })
  signal?.addEventListener('abort', () => {
    if (!isClosed) controller.error(new DOMException('Aborted', 'AbortError'))
    isClosed = true
  })
  const encoder = new TextEncoder()
  return {
    response: new Response(body, {
      headers: { 'Content-Type': 'text/event-stream;charset=UTF-8', 'X-Request-ID': 'stream-request-id', ...headers },
    }),
    write(text: string) {
      if (!isClosed) controller.enqueue(encoder.encode(text))
    },
    writeBytes(bytes: Uint8Array) {
      if (!isClosed) controller.enqueue(bytes)
    },
    close() {
      if (!isClosed) controller.close()
      isClosed = true
    },
    get isClosed() {
      return isClosed
    },
  }
}

/** A promise the test resolves when it chooses, to hold a response in flight. */
export function deferred<T>() {
  let resolve!: (value: T) => void
  const promise = new Promise<T>((done) => {
    resolve = done
  })
  return { promise, resolve }
}
