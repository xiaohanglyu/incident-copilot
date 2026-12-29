import { describe, expect, it, vi } from 'vitest'
import { ApiClient } from '@/api/api-client'
import { createQueryClient } from '@/api/queries'
import { RequestError } from '@/api/request-error'
import { Session } from '@/features/session/session'
import { captureLogs } from '@/test/capture-logs'
import { apiError, eventStream, testBackend, type TestRequest } from '@/test/test-backend'
import { modelLabels, streamReply } from './chat-api'

const PROJECT = 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa'
const PATH = `/api/v1/projects/${PROJECT}/chat/messages`
const MESSAGE = { modelId: 'primary-chat', prompt: 'Hello' }

async function signedInSession(handler: (request: TestRequest) => Response | Promise<Response>) {
  const backend = testBackend({ handlers: { [`POST ${PATH}`]: handler } })
  const session = new Session({ apiClient: new ApiClient(backend.fetch), queryClient: createQueryClient(), submitLogout: () => {} })
  await session.load()
  return { session, backend }
}

async function collect(session: Session, signal = new AbortController().signal) {
  const pieces: string[] = []
  try {
    await streamReply(session, PROJECT, MESSAGE, signal, (text) => pieces.push(text))
    return { pieces, error: null }
  } catch (error) {
    return { pieces, error: error as RequestError }
  }
}

describe('modelLabels', () => {
  it('adds the ID only where display names repeat', () => {
    const labels = modelLabels([
      { id: 'a-chat', displayName: 'Chat' },
      { id: 'b-chat', displayName: 'Chat' },
      { id: 'solo', displayName: 'Solo' },
    ])

    expect([...labels.values()]).toEqual(['Chat (a-chat)', 'Chat (b-chat)', 'Solo'])
  })
})

describe('streamReply', () => {
  it('asks for a stream with the CSRF token and passes each delta on until done', async () => {
    const { session, backend } = await signedInSession(({ signal }) => {
      const stream = eventStream(signal)
      stream.write('event: delta\ndata: {"text":"Requests are back"}\n\n')
      stream.write(': keep-alive\n\nevent: delta\ndata: {"text":" to normal."}\n\nevent: done\ndata: {}\n\n')
      return stream.response
    })

    const result = await collect(session)

    expect(result).toEqual({ pieces: ['Requests are back', ' to normal.'], error: null })
    const [, init] = backend.calls('POST', PATH)[0]!
    expect(init?.headers).toMatchObject({ Accept: 'text/event-stream', 'X-CSRF-TOKEN': 'csrf-token' })
    expect(JSON.parse(String(init?.body))).toEqual(MESSAGE)
  })

  it('rejects with the error event, its code and its request ID, after the text so far', async () => {
    const { session } = await signedInSession(({ signal }) => {
      const stream = eventStream(signal)
      stream.write('event: delta\ndata: {"text":"Partial"}\n\n')
      stream.write('event: error\ndata: {"code":"MODEL_TIMEOUT","message":"The model timed out.","requestId":"req-7"}\n\n')
      return stream.response
    })

    const { pieces, error } = await collect(session)

    expect(pieces).toEqual(['Partial'])
    expect(error).toBeInstanceOf(RequestError)
    expect(error?.message).toBe('The model timed out.')
    expect(error?.requestId).toBe('req-7')
    expect(error?.apiError?.code).toBe('MODEL_TIMEOUT')
  })

  it('treats a stream that ends without done or error as interrupted', async () => {
    const { session } = await signedInSession(({ signal }) => {
      const stream = eventStream(signal)
      stream.write('event: delta\ndata: {"text":"Half"}\n\n')
      stream.close()
      return stream.response
    })

    const { pieces, error } = await collect(session)

    expect(pieces).toEqual(['Half'])
    expect(error?.kind).toBe('network')
    expect(error?.message).toMatch(/stopped before it finished/)
  })

  it('reports an abort as cancelled', async () => {
    const controller = new AbortController()
    const { session } = await signedInSession(({ signal }) => {
      const stream = eventStream(signal)
      stream.write('event: delta\ndata: {"text":"Start"}\n\n')
      return stream.response
    })

    const result = collect(session, controller.signal)
    await new Promise((resolve) => setTimeout(resolve, 0))
    controller.abort()

    expect((await result).error?.kind).toBe('cancelled')
  })

  it('reads an error answered before the stream started as JSON', async () => {
    const { session } = await signedInSession(() => apiError(409, 'MODEL_UNAVAILABLE', 'The model is not available.'))

    const { pieces, error } = await collect(session)

    expect(pieces).toEqual([])
    expect(error?.status).toBe(409)
    expect(error?.apiError?.code).toBe('MODEL_UNAVAILABLE')
  })

  it('refuses a success that is not an event stream', async () => {
    const { session } = await signedInSession(() => new Response('{"text":"x"}', { headers: { 'Content-Type': 'application/json' } }))

    expect((await collect(session)).error?.kind).toBe('invalid-response')
  })
})

describe('streamReply logging', () => {
  const PRIVATE_PROMPT = { modelId: 'primary-chat', prompt: 'Is payroll-db leaking hunter2?' }
  const send = (session: Session, signal = new AbortController().signal) =>
    streamReply(session, PROJECT, PRIVATE_PROMPT, signal, () => {}).then(
      () => null,
      (error: unknown) => error as RequestError,
    )

  it('logs no completed reply when the stream opens, only once done arrives', async () => {
    const logs = captureLogs()
    let stream!: ReturnType<typeof eventStream>
    const { session } = await signedInSession(({ signal }) => {
      stream = eventStream(signal)
      stream.write('event: delta\ndata: {"text":"Partial hunter2 answer"}\n\n')
      return stream.response
    })

    const outcome = send(session)
    await vi.waitFor(() => expect(logs.find('request.completed', { operation: 'POST /api/v1/projects/{id}/chat/messages', status: 200 })).toHaveLength(1))
    expect(logs.events('reply.')).toEqual([])

    stream.write('event: done\ndata: {}\n\n')
    stream.close()

    expect(await outcome).toBeNull()
    expect(logs.events('reply.')).toEqual(['reply.completed'])
    expect(logs.text()).not.toContain('hunter2')
  })

  it('logs an error event as a failed reply with its request ID, and no success', async () => {
    const logs = captureLogs()
    const { session } = await signedInSession(({ signal }) => {
      const stream = eventStream(signal)
      stream.write('event: delta\ndata: {"text":"Partial"}\n\n')
      stream.write('event: error\ndata: {"code":"MODEL_TIMEOUT","message":"The model timed out.","requestId":"req-7"}\n\n')
      return stream.response
    })

    await send(session)

    expect(logs.events('reply.')).toEqual(['reply.failed'])
    expect(logs.find('reply.failed', { requestId: 'req-7', errorCode: 'MODEL_TIMEOUT' })).toHaveLength(1)
    expect(logs.text()).not.toContain('hunter2')
  })

  it('logs a stream that ends without a terminal event as interrupted, not completed', async () => {
    const logs = captureLogs()
    const { session } = await signedInSession(({ signal }) => {
      const stream = eventStream(signal)
      stream.write('event: delta\ndata: {"text":"Half"}\n\n')
      stream.close()
      return stream.response
    })

    await send(session)

    expect(logs.events('reply.')).toEqual(['reply.interrupted'])
  })

  it('logs Stop as a cancelled reply without an unexpected error', async () => {
    const logs = captureLogs()
    const controller = new AbortController()
    const { session } = await signedInSession(({ signal }) => {
      const stream = eventStream(signal)
      stream.write('event: delta\ndata: {"text":"Half"}\n\n')
      setTimeout(() => controller.abort(), 0)
      return stream.response
    })

    const error = await send(session, controller.signal)

    expect(error?.kind).toBe('cancelled')
    expect(logs.events('reply.')).toEqual(['reply.cancelled'])
    expect(logs.entries.filter((entry) => entry.level === 'error')).toEqual([])
  })
})
