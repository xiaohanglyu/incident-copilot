import { vi } from 'vitest'

type Reply = Response | Error | DOMException | (() => Response | Error)

/**
 * A fetch that answers from a script: each path has a queue of replies, used in order.
 * Every call is recorded so tests can check what was sent.
 */
export function fakeFetch(script: Record<string, Reply[]>) {
  const queues = new Map(Object.entries(script).map(([path, replies]) => [path, [...replies]]))
  const fetch = vi.fn(async (input: RequestInfo | URL, _init?: RequestInit) => {
    const path = String(input).split('?')[0]!
    const reply = queues.get(path)?.shift()
    if (!reply) throw new Error(`No reply scripted for ${String(input)}`)
    const value = typeof reply === 'function' ? reply() : reply
    if (!(value instanceof Response)) throw value
    return value
  })
  const callsTo = (path: string) => fetch.mock.calls.filter(([input]) => String(input).split('?')[0] === path)
  return { fetch: fetch as unknown as typeof globalThis.fetch & typeof fetch, callsTo, mock: fetch }
}

export function json(body: unknown, status = 200, headers: Record<string, string> = {}) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json', 'X-Request-ID': 'header-request-id', ...headers },
  })
}

export function noContent() {
  return new Response(null, { status: 204 })
}

export function apiError(status: number, code: string, message: string, requestId = 'body-request-id') {
  return json({ code, message, requestId }, status)
}

export const csrf = (token = 'token-1') => json({ headerName: 'X-CSRF-TOKEN', token })
