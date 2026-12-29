import { describe, expect, it, vi } from 'vitest'
import { apiError, csrf, fakeFetch, json, noContent } from '@/test/fake-fetch'
import { captureLogs } from '@/test/capture-logs'
import { ApiClient, operationOf } from './api-client'
import { asObject, requiredString } from './decoders'
import { RequestError } from './request-error'

const decodeName = (body: unknown) => requiredString(asObject(body, 'item'), 'name')

async function failure(promise: Promise<unknown>): Promise<RequestError> {
  const error = await promise.then(
    () => {
      throw new Error('expected the request to fail')
    },
    (reason: unknown) => reason,
  )
  expect(error).toBeInstanceOf(RequestError)
  return error as RequestError
}

describe('ApiClient reads', () => {
  it('returns the decoded JSON payload of a successful read', async () => {
    const { fetch, mock } = fakeFetch({ '/api/v1/items/1': [json({ name: 'Checkout' })] })

    const name = await new ApiClient(fetch).request('/api/v1/items/1', { decode: decodeName })

    expect(name).toBe('Checkout')
    expect(mock.mock.calls[0]![1]).toMatchObject({ method: 'GET', credentials: 'same-origin' })
  })

  it('makes no startup or CSRF request for a read', async () => {
    const { fetch, mock } = fakeFetch({ '/api/v1/items': [json({ name: 'a' })] })

    await new ApiClient(fetch).request('/api/v1/items', { decode: decodeName })

    expect(mock).toHaveBeenCalledTimes(1)
  })

  it('reports 401 and 403 as different kinds of error', async () => {
    const { fetch } = fakeFetch({
      '/api/v1/me': [apiError(401, 'UNAUTHENTICATED', 'Sign in first.')],
      '/api/v1/users': [apiError(403, 'FORBIDDEN', 'Not allowed.')],
    })
    const client = new ApiClient(fetch)

    const unauthenticated = await failure(client.request('/api/v1/me'))
    const forbidden = await failure(client.request('/api/v1/users'))

    expect(unauthenticated).toMatchObject({ kind: 'unauthenticated', status: 401, message: 'Sign in first.' })
    expect(forbidden).toMatchObject({ kind: 'forbidden', status: 403, message: 'Not allowed.' })
  })

  it('keeps the ApiError body and its request ID', async () => {
    const { fetch } = fakeFetch({
      '/api/v1/projects': [
        json(
          {
            code: 'INVALID_REQUEST',
            message: 'Name is required.',
            requestId: 'req-42',
            fieldErrors: [{ field: 'name', message: 'must not be blank' }],
          },
          400,
        ),
      ],
    })

    const error = await failure(new ApiClient(fetch).request('/api/v1/projects'))

    expect(error).toMatchObject({ kind: 'http', status: 400, requestId: 'req-42', message: 'Name is required.' })
    expect(error.apiError).toEqual({
      code: 'INVALID_REQUEST',
      message: 'Name is required.',
      requestId: 'req-42',
      fieldErrors: [{ field: 'name', message: 'must not be blank' }],
    })
  })

  it('takes the request ID from the header when the error has no ApiError body', async () => {
    const { fetch } = fakeFetch({
      '/api/v1/items': [new Response('Bad gateway', { status: 502, headers: { 'X-Request-ID': 'req-502' } })],
    })

    const error = await failure(new ApiClient(fetch).request('/api/v1/items'))

    expect(error).toMatchObject({ kind: 'http', status: 502, requestId: 'req-502', apiError: undefined })
    expect(error.isRetryable).toBe(true)
  })

  it('reports a body that is not JSON as an invalid response', async () => {
    const { fetch } = fakeFetch({ '/api/v1/items': [new Response('<html>', { status: 200 })] })

    const error = await failure(new ApiClient(fetch).request('/api/v1/items', { decode: decodeName }))

    expect(error.kind).toBe('invalid-response')
    expect(error.isRetryable).toBe(true)
  })

  it('reports JSON of the wrong shape as an invalid response', async () => {
    const { fetch } = fakeFetch({ '/api/v1/items': [json({ title: 'no name' })] })

    const error = await failure(new ApiClient(fetch).request('/api/v1/items', { decode: decodeName }))

    expect(error.kind).toBe('invalid-response')
  })

  it('reports a failed connection as a network error that can be retried', async () => {
    const { fetch } = fakeFetch({ '/api/v1/items': [new TypeError('Failed to fetch')] })

    const error = await failure(new ApiClient(fetch).request('/api/v1/items'))

    expect(error).toMatchObject({ kind: 'network', isRetryable: true })
  })

  it('reports an aborted read as cancelled', async () => {
    const controller = new AbortController()
    controller.abort()
    const { fetch } = fakeFetch({ '/api/v1/items': [new DOMException('Aborted', 'AbortError')] })

    const error = await failure(new ApiClient(fetch).request('/api/v1/items', { signal: controller.signal }))

    expect(error.kind).toBe('cancelled')
  })

  it('does not treat 401, 403 or 400 as retryable', () => {
    expect(new RequestError('unauthenticated', 'x', { status: 401 }).isRetryable).toBe(false)
    expect(new RequestError('forbidden', 'x', { status: 403 }).isRetryable).toBe(false)
    expect(new RequestError('http', 'x', { status: 400 }).isRetryable).toBe(false)
  })
})

describe('ApiClient writes', () => {
  it('sends the CSRF token under the header name the backend returned', async () => {
    const { fetch, callsTo } = fakeFetch({
      '/api/v1/csrf': [json({ headerName: 'X-XSRF-CUSTOM', token: 'abc' })],
      '/api/v1/projects': [json({ name: 'Commerce' }, 201)],
    })

    const name = await new ApiClient(fetch).request('/api/v1/projects', {
      method: 'POST',
      body: { name: 'Commerce' },
      decode: decodeName,
    })

    expect(name).toBe('Commerce')
    const [, init] = callsTo('/api/v1/projects')[0]!
    expect(init).toMatchObject({ method: 'POST', body: '{"name":"Commerce"}' })
    expect(init!.headers).toMatchObject({ 'X-XSRF-CUSTOM': 'abc', 'Content-Type': 'application/json' })
  })

  it('loads the token once and reuses it for later writes', async () => {
    const { fetch, callsTo } = fakeFetch({
      '/api/v1/csrf': [csrf('first')],
      '/api/v1/items': [noContent(), noContent()],
    })
    const client = new ApiClient(fetch)

    await client.request('/api/v1/items', { method: 'DELETE' })
    await client.request('/api/v1/items', { method: 'DELETE' })

    expect(callsTo('/api/v1/csrf')).toHaveLength(1)
    expect(callsTo('/api/v1/items')[1]![1]!.headers).toMatchObject({ 'X-CSRF-TOKEN': 'first' })
  })

  it('never reuses a discarded token', async () => {
    const { fetch, callsTo } = fakeFetch({
      '/api/v1/csrf': [csrf('old'), csrf('new')],
      '/api/v1/items': [noContent(), noContent()],
    })
    const client = new ApiClient(fetch)
    await client.request('/api/v1/items', { method: 'DELETE' })

    client.discardCsrfToken()
    await client.request('/api/v1/items', { method: 'DELETE' })

    expect(callsTo('/api/v1/items')[1]![1]!.headers).toMatchObject({ 'X-CSRF-TOKEN': 'new' })
  })

  it('uses a refreshed token for the next write', async () => {
    const { fetch, callsTo } = fakeFetch({
      '/api/v1/csrf': [csrf('old'), csrf('refreshed')],
      '/api/v1/items': [noContent()],
    })
    const client = new ApiClient(fetch)
    await client.refreshCsrfToken()

    const token = await client.refreshCsrfToken()
    await client.request('/api/v1/items', { method: 'DELETE' })

    expect(token.token).toBe('refreshed')
    expect(callsTo('/api/v1/items')[0]![1]!.headers).toMatchObject({ 'X-CSRF-TOKEN': 'refreshed' })
  })

  it('does not send the write when the token cannot be loaded', async () => {
    const { fetch, callsTo } = fakeFetch({
      '/api/v1/csrf': [apiError(503, 'SERVICE_UNAVAILABLE', 'Down', 'req-csrf')],
    })

    const error = await failure(new ApiClient(fetch).request('/api/v1/items', { method: 'DELETE' }))

    expect(error).toMatchObject({ kind: 'csrf-unavailable', requestId: 'req-csrf' })
    expect(callsTo('/api/v1/items')).toHaveLength(0)
  })

  it('tries to load the token again on the next write after a failure', async () => {
    const { fetch, callsTo } = fakeFetch({
      '/api/v1/csrf': [new TypeError('offline'), csrf('second')],
      '/api/v1/items': [noContent()],
    })
    const client = new ApiClient(fetch)
    await failure(client.request('/api/v1/items', { method: 'DELETE' }))

    await client.request('/api/v1/items', { method: 'DELETE' })

    expect(callsTo('/api/v1/csrf')).toHaveLength(2)
    expect(callsTo('/api/v1/items')).toHaveLength(1)
  })

  it('handles 204 without reading a body', async () => {
    const { fetch } = fakeFetch({ '/api/v1/csrf': [csrf()], '/api/v1/items': [noContent()] })

    const result = await new ApiClient(fetch).request('/api/v1/items', { method: 'PUT', decode: decodeName })

    expect(result).toBeUndefined()
  })

  it('sends a failed write only once', async () => {
    const { fetch, callsTo } = fakeFetch({
      '/api/v1/csrf': [csrf()],
      '/api/v1/items': [apiError(500, 'INTERNAL_ERROR', 'Boom')],
    })

    const error = await failure(new ApiClient(fetch).request('/api/v1/items', { method: 'POST', body: {} }))

    expect(error.status).toBe(500)
    expect(callsTo('/api/v1/items')).toHaveLength(1)
  })
})

describe('ApiClient request logging', () => {
  const INCIDENT = '0193e4b8-7c2a-7d5e-b3f1-2a4c6e8d0f12'
  const SECRET = 'Payroll-db password is hunter2'

  it('logs the start and completion of a successful write, with the operation and request ID', async () => {
    const logs = captureLogs()
    const { fetch } = fakeFetch({ '/api/v1/csrf': [csrf()], [`/api/v1/incidents/${INCIDENT}`]: [json({ name: 'ok' }, 200)] })

    await new ApiClient(fetch).request(`/api/v1/incidents/${INCIDENT}?q=${encodeURIComponent(SECRET)}`, {
      method: 'PATCH',
      body: { description: SECRET },
      decode: decodeName,
    })

    const operation = 'PATCH /api/v1/incidents/{id}'
    expect(logs.find('request.started', { operation, method: 'PATCH' })).toHaveLength(1)
    expect(logs.find('request.completed', { operation, status: 200, requestId: 'header-request-id' })).toHaveLength(1)
    expect(logs.text()).not.toContain('hunter2')
    expect(logs.text()).not.toContain(INCIDENT)
    expect(logs.text()).not.toContain('token-1')
  })

  it('logs a failure with the request ID from the error body, or from the header without one', async () => {
    const logs = captureLogs()
    const { fetch } = fakeFetch({
      '/api/v1/items': [apiError(409, 'CONFLICT', SECRET, 'req-body'), new Response('oops', { status: 400, headers: { 'X-Request-ID': 'req-header' } })],
    })
    const client = new ApiClient(fetch)

    await failure(client.request('/api/v1/items'))
    await failure(client.request('/api/v1/items'))

    expect(logs.find('request.failed', { status: 409, requestId: 'req-body', errorCode: 'CONFLICT', errorKind: 'http' })).toHaveLength(1)
    expect(logs.find('request.failed', { status: 400, requestId: 'req-header' })).toHaveLength(1)
    expect(logs.entries.every((entry) => entry.level === 'debug')).toBe(true)
    expect(logs.text()).not.toContain('hunter2')
  })

  it('logs one failure outcome for a network failure without a response', async () => {
    const logs = captureLogs()
    const { fetch } = fakeFetch({ '/api/v1/items': [new TypeError('Failed to fetch')] })

    await failure(new ApiClient(fetch).request('/api/v1/items'))

    expect(logs.events('request.')).toEqual(['request.started', 'request.failed'])
    expect(logs.find('request.failed', { errorKind: 'network' })[0]?.fields.status).toBeUndefined()
  })

  it('logs a cancelled request as cancelled, not as a failure', async () => {
    const logs = captureLogs()
    const controller = new AbortController()
    controller.abort()
    const { fetch } = fakeFetch({ '/api/v1/items': [new DOMException('Aborted', 'AbortError')] })

    await failure(new ApiClient(fetch).request('/api/v1/items', { signal: controller.signal }))

    expect(logs.events('request.')).toEqual(['request.started', 'request.cancelled'])
    expect(logs.entries.some((entry) => entry.level === 'error')).toBe(false)
  })

  it('logs a request cancelled while its body is still arriving as cancelled, not as a broken response', async () => {
    const logs = captureLogs()
    const controller = new AbortController()
    const body = new ReadableStream({
      start(stream) {
        stream.enqueue(new TextEncoder().encode('{"name":'))
        controller.signal.addEventListener('abort', () => stream.error(new DOMException('Aborted', 'AbortError')))
      },
    })
    const { fetch } = fakeFetch({ '/api/v1/items': [new Response(body, { status: 200 })] })

    const outcome = failure(new ApiClient(fetch).request('/api/v1/items', { signal: controller.signal, decode: decodeName }))
    await vi.waitFor(() => expect(body.locked).toBe(true))
    controller.abort()

    expect((await outcome).kind).toBe('cancelled')
    expect(logs.events('request.')).toEqual(['request.started', 'request.cancelled'])
    expect(logs.entries.some((entry) => entry.level === 'error')).toBe(false)
  })

  it('logs a server error or a broken response once as an unexpected error', async () => {
    const logs = captureLogs()
    const { fetch } = fakeFetch({ '/api/v1/items': [apiError(500, 'INTERNAL_ERROR', 'Boom.'), json({ wrong: true })] })
    const client = new ApiClient(fetch)

    await failure(client.request('/api/v1/items'))
    await failure(client.request('/api/v1/items', { decode: decodeName }))

    const errors = logs.entries.filter((entry) => entry.level === 'error')
    expect(errors.map((entry) => [entry.event, entry.fields.errorKind])).toEqual([
      ['request.failed', 'http'],
      ['request.failed', 'invalid-response'],
    ])
    expect(logs.events('request.failed')).toHaveLength(2)
  })

  it('names an operation by method and path, without the query and with UUIDs replaced', () => {
    expect(operationOf('GET', `/api/v1/projects/${INCIDENT}/incidents?search=secret&page=0`)).toBe('GET /api/v1/projects/{id}/incidents')
    expect(operationOf('PATCH', '/api/v1/models/local-gemma')).toBe('PATCH /api/v1/models/local-gemma')
  })
})
