import { describe, expect, it } from 'vitest'
import { createTestSession } from '@/test/render-app'
import { alice, apiError, deferred, json, testBackend } from '@/test/test-backend'

const bob = { id: '22222222-2222-4222-8222-222222222222', displayName: 'Bob Li', email: 'bob@example.com' }

describe('Session', () => {
  it('signs in the user the backend knows and loads a fresh CSRF token', async () => {
    const backend = testBackend()
    const { session } = createTestSession(backend)

    await session.load()

    expect(session.getState()).toEqual({ status: 'authenticated', user: alice })
    await expect.poll(() => backend.calls('GET', '/api/v1/csrf').length).toBe(1)
  })

  it('treats a 401 on first load as signed out, not expired', async () => {
    const { session } = createTestSession(testBackend({ user: null }))

    await session.load()

    expect(session.getState()).toEqual({ status: 'signed-out' })
  })

  it('reports an unreachable backend as unavailable', async () => {
    const backend = testBackend({ handlers: { 'GET /api/v1/me': () => apiError(503, 'SERVICE_UNAVAILABLE') } })
    const { session } = createTestSession(backend)

    await session.load()

    expect(session.getState()).toMatchObject({ status: 'unavailable', error: { status: 503 } })
  })

  it('expires a known session on a 401 and clears cached data and the CSRF token', async () => {
    let isSignedIn = true
    const backend = testBackend({
      handlers: {
        'GET /api/v1/projects': () => (isSignedIn ? json({ ok: true }) : apiError(401, 'UNAUTHENTICATED')),
      },
    })
    const { session, queryClient } = createTestSession(backend)
    await session.load()
    queryClient.setQueryData(['user', alice.id, 'projects'], ['cached'])
    isSignedIn = false

    await expect(session.request('/api/v1/projects')).rejects.toMatchObject({ kind: 'unauthenticated' })

    expect(session.getState()).toEqual({ status: 'expired' })
    expect(queryClient.getQueryCache().getAll()).toHaveLength(0)
  })

  it('drops a response that arrives after the session expired', async () => {
    const slow = deferred<Response>()
    const backend = testBackend({
      handlers: {
        'GET /api/v1/projects': () => slow.promise,
        'GET /api/v1/users': () => apiError(401, 'UNAUTHENTICATED'),
      },
    })
    const { session } = createTestSession(backend)
    await session.load()
    const pending = session.request('/api/v1/projects', { decode: (body) => body })

    await session.request('/api/v1/users').catch(() => {})
    slow.resolve(json({ secret: 'old data' }))

    await expect(pending).rejects.toMatchObject({ kind: 'cancelled' })
    expect(session.getState()).toEqual({ status: 'expired' })
  })

  it('never lets the previous account’s late response reach the next account', async () => {
    const slow = deferred<Response>()
    let currentUser = alice
    const backend = testBackend({
      handlers: {
        'GET /api/v1/me': () => json(currentUser),
        'GET /api/v1/projects': () => slow.promise,
      },
    })
    const { session, queryClient } = createTestSession(backend)
    await session.load()
    const pending = queryClient.fetchQuery({
      queryKey: ['user', alice.id, 'projects'],
      queryFn: () => session.request('/api/v1/projects', { decode: (body) => body }),
    })

    currentUser = bob
    await session.load()
    slow.resolve(json({ project: 'Alice only' }))

    await expect(pending).rejects.toBeTruthy()
    expect(session.getState()).toEqual({ status: 'authenticated', user: bob })
    expect(queryClient.getQueryData(['user', alice.id, 'projects'])).toBeUndefined()
  })

  it('expires the session, sending nothing, when the CSRF token for a write gets a 401', async () => {
    const backend = testBackend({
      handlers: {
        'GET /api/v1/csrf': () => apiError(401, 'UNAUTHENTICATED'),
        'POST /api/v1/projects': () => json({}),
      },
    })
    const { session } = createTestSession(backend)
    await session.load()

    await expect(session.request('/api/v1/projects', { method: 'POST', body: {} })).rejects.toMatchObject({
      kind: 'csrf-unavailable',
    })

    expect(backend.calls('POST', '/api/v1/projects')).toHaveLength(0)
    expect(session.getState()).toEqual({ status: 'expired' })
  })

  it('posts the logout form with the CSRF token and ends the session first', async () => {
    const { session, submitLogout, queryClient } = createTestSession(testBackend())
    await session.load()
    queryClient.setQueryData(['user', alice.id, 'grants'], { roles: [], permissions: [] })

    await session.logout()

    expect(submitLogout).toHaveBeenCalledWith({ headerName: 'X-CSRF-TOKEN', token: 'csrf-token' })
    expect(session.getState()).toEqual({ status: 'signed-out' })
    expect(queryClient.getQueryCache().getAll()).toHaveLength(0)
  })

  it('keeps the session and sends nothing when the logout token cannot be loaded', async () => {
    const backend = testBackend({ handlers: { 'GET /api/v1/csrf': () => apiError(503, 'SERVICE_UNAVAILABLE') } })
    const { session, submitLogout } = createTestSession(backend)
    await session.load()

    await expect(session.logout()).rejects.toMatchObject({ kind: 'csrf-unavailable' })

    expect(submitLogout).not.toHaveBeenCalled()
    expect(session.getState()).toMatchObject({ status: 'authenticated' })
  })
})
