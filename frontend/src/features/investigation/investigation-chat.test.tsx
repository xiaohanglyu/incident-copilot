import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import type { Grants } from '@/features/access/grants'
import type { Incident, IncidentStatus } from '@/features/incidents/incident-api'
import { captureLogs } from '@/test/capture-logs'
import { renderApp } from '@/test/render-app'
import { act } from 'react'
import { alice, apiError, deferred, eventStream, json, page, testBackend, type TestRequest } from '@/test/test-backend'
import type { InvestigationMessage, InvestigationSession } from './investigation-api'
import { sessionLabels } from './investigation-sessions'

const PROJECT = 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa'
const INCIDENT = '0193e4b8-7c2a-7d5e-b3f1-2a4c6e8d0f12'
const SESSION = '0193e4b8-9999-7d5e-b3f1-2a4c6e8d0f12'
const NEW_SESSION = '0193e4b8-aaaa-7d5e-b3f1-2a4c6e8d0f99'
const BOB = { id: '22222222-2222-4222-8222-222222222222', displayName: 'Bob Li' }
const project = { id: PROJECT, name: 'Commerce', description: null, status: 'ACTIVE', createdBy: alice.id, createdAt: '2026-01-01T00:00:00Z', updatedAt: '2026-01-01T00:00:00Z' }
const incidentPath = `/api/v1/projects/${PROJECT}/incidents/${INCIDENT}`
const sessionsPath = `${incidentPath}/investigation-sessions`
const MODELS = [
  { id: 'local-gemma', displayName: 'Gemma' },
  { id: 'hosted-chat', displayName: 'Hosted Chat' },
]

function grantsFor(role: string, permissions: string[]): Grants {
  return {
    roles: [{ role, projectId: PROJECT }],
    permissions: permissions.map((permission) => ({ permission, scope: 'PROJECT', projectId: PROJECT })),
  }
}

const onCall = grantsFor('ON_CALL_ENGINEER', ['VIEW_PROJECT', 'VIEW_INCIDENT', 'CREATE_INCIDENT'])

function incident(status: IncidentStatus, overrides: Partial<Incident['actions']> = {}, version = 1): Incident {
  const isActive = status === 'OPEN' || status === 'INVESTIGATING'
  return {
    id: INCIDENT,
    incidentNumber: 'INC-0000-00JK-MNPV',
    projectId: PROJECT,
    title: 'Checkout requests time out',
    description: 'Customers cannot pay.',
    severity: 'SEV2',
    status,
    affectedServices: [],
    symptoms: null,
    occurredAt: null,
    additionalContext: null,
    createdBy: { id: alice.id, displayName: 'Alice Chen' },
    investigator: { id: alice.id, displayName: 'Alice Chen' },
    createdAt: '2026-12-16T08:30:00Z',
    updatedAt: '2026-12-16T08:30:00Z',
    version,
    actions: {
      canEditDetails: isActive,
      transitions: [],
      canViewInvestigationHistory: true,
      canSendInvestigationMessage: isActive,
      ...overrides,
    },
  }
}

function savedSession(overrides: Partial<InvestigationSession> = {}): InvestigationSession {
  return {
    id: SESSION,
    incidentId: INCIDENT,
    title: 'Investigation',
    isDefault: true,
    modelId: 'local-gemma',
    modelAvailable: true,
    createdBy: { id: alice.id, displayName: 'Alice Chen' },
    createdAt: '2026-12-16T09:00:00Z',
    updatedAt: '2026-12-16T09:00:00Z',
    version: 1,
    ...overrides,
  }
}

function pair(sequence: number, question: string, answer: string, status: InvestigationMessage['status'] = 'COMPLETE'): InvestigationMessage[] {
  return [
    { id: `m${sequence}`, sequence, role: 'USER', content: question, status: 'COMPLETE', modelId: null, createdAt: '2026-12-16T09:00:00Z' },
    { id: `m${sequence + 1}`, sequence: sequence + 1, role: 'ASSISTANT', content: answer, status, modelId: 'local-gemma', createdAt: '2026-12-16T09:00:01Z' },
  ]
}

type ChatBackendOptions = {
  initial: Incident
  session?: InvestigationSession | null
  messages?: InvestigationMessage[]
  /** Answers a Send instead of the model, such as a timeout. */
  failSend?: (request: TestRequest) => Response | null | Promise<Response | null>
  /** Saves the pair and starts the investigation as the server does, then answers 504. */
  timesOutAfterSaving?: boolean
  /** More sessions besides the default, newest first. */
  others?: InvestigationSession[]
  /** Holds each incident read until it resolves, such as the reload after a Send. */
  incidentGate?: () => Promise<void>
  /** Holds each read of a session by ID until it resolves, such as opening an uncached chat. */
  sessionGate?: (sessionId: string) => Promise<void> | undefined
  /** Holds each read of the default session's messages until it resolves, such as a slow history reload. */
  messagesGate?: () => Promise<void> | undefined
  /** Holds each read of the list of chats until it resolves. */
  listGate?: () => Promise<void> | undefined
  /** Answers a read of the list of chats instead, such as an outage. */
  failList?: () => Response | null
  /** Streams the reply through this instead of answering at once. */
  streamSend?: (request: TestRequest, stream: ReturnType<typeof eventStream>, save: (content: string, status: InvestigationMessage['status']) => void) => void
}

const wantsStream = (request: TestRequest) => (request.headers.accept ?? request.headers.Accept ?? '').includes('text/event-stream')

/** An incident with a conversation that behaves as the server does, recording every Send. */
function chatBackend({
  initial,
  session = null,
  messages = [],
  failSend,
  timesOutAfterSaving = false,
  incidentGate,
  sessionGate,
  messagesGate,
  listGate,
  failList,
  streamSend,
  others = [],
}: ChatBackendOptions) {
  let current = initial
  let stored = session
  let extra = [...others]
  const saved = [...messages]
  const sends: TestRequest[] = []
  const edits: TestRequest[] = []

  /** A session handler for each known ID: the default and the one New Chat makes. */
  function sessionHandlers(id: string) {
    const find = () => (stored?.id === id ? stored : extra.find((candidate) => candidate.id === id))
    return {
      [`GET ${sessionsPath}/${id}`]: async () => {
        // Read as the request arrives, so a held answer can be older than a later change.
        const found = find()
        await sessionGate?.(id)
        return found ? json(found) : apiError(404, 'INVESTIGATION_SESSION_NOT_FOUND', 'Investigation session not found.')
      },
      [`PATCH ${sessionsPath}/${id}`]: (request: TestRequest) => {
        edits.push(request)
        const found = find()
        const body = request.body as { version: number; title?: string; modelId?: string }
        if (!found) return apiError(404, 'INVESTIGATION_SESSION_NOT_FOUND', 'Investigation session not found.')
        if (body.version !== found.version) return apiError(409, 'INVESTIGATION_SESSION_VERSION_CONFLICT', 'The conversation changed.')
        const { version: _version, ...change } = body
        const updated = { ...found, ...change, version: found.version + 1 }
        if (stored?.id === id) stored = updated
        else extra = extra.map((candidate) => (candidate.id === id ? updated : candidate))
        return json(updated)
      },
    }
  }

  /** Saves the pair as the server does: the reply pending until it ends. */
  function answer(request: TestRequest, prompt: string, modelId: string) {
    const next = saved.length + 1
    saved.push(
      { id: `m${next}`, sequence: next, role: 'USER', content: prompt, status: 'COMPLETE', modelId: null, createdAt: '2026-12-16T10:00:00Z' },
      { id: `m${next + 1}`, sequence: next + 1, role: 'ASSISTANT', content: '', status: 'PENDING', modelId, createdAt: '2026-12-16T10:00:01Z' },
    )
    const save = (content: string, status: InvestigationMessage['status']) => {
      saved[next] = { ...saved[next]!, content, status }
    }
    if (!wantsStream(request)) {
      save(`Answer to: ${prompt}`, 'COMPLETE')
      return json(saved[next])
    }

    const stream = eventStream(request.signal)
    if (streamSend) {
      streamSend(request, stream, save)
    } else {
      stream.write(`event: delta\ndata: ${JSON.stringify({ text: `Answer to: ${prompt}` })}\n\n`)
      save(`Answer to: ${prompt}`, 'COMPLETE')
      stream.write('event: done\ndata: {}\n\n')
      stream.close()
    }
    return stream.response
  }

  const backend = testBackend({
    grants: onCall,
    handlers: {
      'GET /api/v1/projects': ({ search }) => page([project], search),
      [`GET /api/v1/projects/${PROJECT}`]: () => json(project),
      [`GET /api/v1/projects/${PROJECT}/models`]: ({ search }) => page(MODELS, search),
      [`GET ${incidentPath}`]: async () => {
        await incidentGate?.()
        return json(current)
      },
      [`GET ${incidentPath}/timeline`]: ({ search }) => page([], search),
      [`GET ${sessionsPath}/default`]: () => (stored ? json(stored) : new Response(null, { status: 204 })),
      [`GET ${sessionsPath}/${SESSION}/messages`]: async ({ search }) => {
        await messagesGate?.()
        return page([...saved].reverse(), search)
      },
      [`GET ${sessionsPath}/${NEW_SESSION}/messages`]: ({ search }) => page([], search),
      [`GET ${sessionsPath}`]: async ({ search }) => {
        const listed = [...extra, ...(stored ? [stored] : [])]
        await listGate?.()
        return failList?.() ?? page(listed, search)
      },
      [`POST ${sessionsPath}`]: (request) => {
        edits.push(request)
        const body = request.body as { modelId: string; title?: string }
        const created = savedSession({ id: NEW_SESSION, modelId: body.modelId, title: body.title ?? 'New Chat', isDefault: !stored, createdAt: '2026-12-16T11:00:00Z' })
        if (stored) extra = [created, ...extra]
        else stored = created
        return json(created, 201)
      },
      ...sessionHandlers(SESSION),
      ...sessionHandlers(NEW_SESSION),
      [`POST ${sessionsPath}/default/messages`]: async (request) => {
        sends.push(request)
        const failure = await failSend?.(request)
        if (failure) return failure
        const body = request.body as { modelId: string; prompt: string; incidentVersion: number }
        if (stored) return apiError(409, 'DEFAULT_SESSION_EXISTS', 'The incident already has a conversation.')
        if (current.status === 'OPEN') {
          current = incident('INVESTIGATING', {}, current.version + 1)
        }
        stored = savedSession({ modelId: body.modelId })
        if (timesOutAfterSaving) {
          saved.push(...pair(saved.length + 1, body.prompt, '', 'FAILED'))
          return apiError(504, 'MODEL_TIMEOUT', 'The model timed out.')
        }
        return answer(request, body.prompt, body.modelId)
      },
      [`POST ${sessionsPath}/${SESSION}/messages`]: async (request) => {
        sends.push(request)
        const failure = await failSend?.(request)
        if (failure) return failure
        const body = request.body as { prompt: string; version: number }
        if (!stored || body.version !== stored.version) {
          return apiError(409, 'INVESTIGATION_SESSION_VERSION_CONFLICT', 'The conversation changed.')
        }
        stored = { ...stored, version: stored.version + 1 }
        return answer(request, body.prompt, stored.modelId)
      },
    },
  })
  return {
    ...backend,
    sends,
    edits,
    current: () => current,
    setIncident: (next: Incident) => {
      current = next
    },
    /** Saves a change to one message, as the server does when a pending reply ends. */
    updateMessage: (id: string, change: Partial<InvestigationMessage>) => {
      const index = saved.findIndex((message) => message.id === id)
      saved[index] = { ...saved[index]!, ...change }
    },
    /** The sender loses history access, as when removed from the project. */
    revoke: () => {
      current = { ...current, actions: { ...current.actions, canViewInvestigationHistory: false, canSendInvestigationMessage: false } }
    },
  }
}

const workspace = () => screen.getByRole('region', { name: 'Investigation' })

describe('Investigation chat', () => {
  it('starts the investigation with the first Send, and choosing a model or typing sends nothing', async () => {
    const backend = chatBackend({ initial: incident('OPEN') })
    await renderApp(`/projects/${PROJECT}/incidents/${INCIDENT}`, backend)

    const area = await screen.findByRole('region', { name: 'Investigation' })
    expect(await within(area).findByText(/Sending the first message starts it/)).toBeInTheDocument()
    const send = within(area).getByRole('button', { name: 'Send and Start Investigation' })
    expect(send).toBeDisabled()

    await userEvent.selectOptions(within(area).getByLabelText('Model'), 'hosted-chat')
    await userEvent.type(within(area).getByLabelText('Message'), 'Why do checkout requests time out?')
    expect(backend.sends).toHaveLength(0)
    expect(backend.current().status).toBe('OPEN')

    await userEvent.click(send)

    expect(await within(workspace()).findByText('Answer to: Why do checkout requests time out?')).toBeInTheDocument()
    expect(within(workspace()).getByText('Reply from hosted-chat')).toBeInTheDocument()
    expect(backend.sends[0]!.body).toEqual({ modelId: 'hosted-chat', prompt: 'Why do checkout requests time out?', incidentVersion: 1 })
    expect(await screen.findByText('Investigating')).toBeInTheDocument()
    expect(within(workspace()).getByRole('button', { name: 'Send' })).toBeDisabled()
    expect(within(workspace()).getByLabelText('Message')).toHaveValue('')
  })

  it('offers plain Send for the first message after a manual start', async () => {
    await renderApp(`/projects/${PROJECT}/incidents/${INCIDENT}`, chatBackend({ initial: incident('INVESTIGATING', {}, 2) }))

    const area = await screen.findByRole('region', { name: 'Investigation' })
    expect(await within(area).findByRole('button', { name: 'Send' })).toBeInTheDocument()
    expect(within(area).queryByText(/Sending the first message starts it/)).not.toBeInTheDocument()
  })

  it('keeps the draft after a timeout, never sends it again on its own, and lets the investigator send again', async () => {
    let fails = true
    const backend = chatBackend({
      initial: incident('INVESTIGATING', {}, 2),
      session: savedSession(),
      messages: pair(1, 'Why slow?', 'The database.'),
      failSend: () => (fails ? apiError(504, 'MODEL_TIMEOUT', 'The model timed out.') : null),
    })
    await renderApp(`/projects/${PROJECT}/incidents/${INCIDENT}`, backend)

    const area = await screen.findByRole('region', { name: 'Investigation' })
    await userEvent.type(await within(area).findByLabelText('Message'), 'What next?')
    await userEvent.click(within(area).getByRole('button', { name: 'Send' }))

    expect(await within(area).findByRole('alert')).toHaveTextContent('The model did not answer in time. You can send again.')
    expect(within(area).getByLabelText('Message')).toHaveValue('What next?')
    expect(backend.sends).toHaveLength(1)

    fails = false
    await userEvent.click(within(area).getByRole('button', { name: 'Send' }))
    expect(await within(area).findByText('Answer to: What next?')).toBeInTheDocument()
    expect(backend.sends.map((send) => send.body)).toEqual([
      { prompt: 'What next?', version: 1 },
      { prompt: 'What next?', version: 1 },
    ])
  })

  it('keeps the draft and the error when the first Send times out after the server saved it', async () => {
    const backend = chatBackend({ initial: incident('OPEN'), timesOutAfterSaving: true })
    await renderApp(`/projects/${PROJECT}/incidents/${INCIDENT}`, backend)

    const area = await screen.findByRole('region', { name: 'Investigation' })
    await userEvent.selectOptions(await within(area).findByLabelText('Model'), 'local-gemma')
    await userEvent.type(within(area).getByLabelText('Message'), 'Why slow?')
    await userEvent.click(within(area).getByRole('button', { name: 'Send and Start Investigation' }))

    expect(await within(workspace()).findByText(/No reply: the model failed/)).toBeInTheDocument()
    expect(within(workspace()).getByRole('alert')).toHaveTextContent('The model did not answer in time.')
    expect(within(workspace()).getByLabelText('Message')).toHaveValue('Why slow?')
    expect(await screen.findByText('Investigating')).toBeInTheDocument()
    expect(backend.sends).toHaveLength(1)
  })

  it('shows the newest messages in order and loads older ones above them', async () => {
    const messages = Array.from({ length: 12 }, (_, index) => pair(index * 2 + 1, `Question ${index + 1}`, `Answer ${index + 1}`)).flat()
    await renderApp(
      `/projects/${PROJECT}/incidents/${INCIDENT}`,
      chatBackend({ initial: incident('INVESTIGATING', {}, 2), session: savedSession(), messages }),
    )

    const conversation = await screen.findByRole('list', { name: 'Conversation' })
    const texts = () => within(conversation).getAllByRole('listitem').map((item) => item.textContent)
    expect(texts()).toHaveLength(20)
    expect(texts()[0]).toContain('Question 3')
    expect(texts().at(-1)).toContain('Answer 12')

    await userEvent.click(screen.getByRole('button', { name: 'Load older messages' }))

    await waitFor(() => expect(texts()).toHaveLength(24))
    expect(texts()[0]).toContain('Question 1')
    expect(screen.queryByRole('button', { name: 'Load older messages' })).not.toBeInTheDocument()
  })

  it('shows a failed or interrupted reply as no reply', async () => {
    await renderApp(
      `/projects/${PROJECT}/incidents/${INCIDENT}`,
      chatBackend({
        initial: incident('INVESTIGATING', {}, 2),
        session: savedSession({ version: 2 }),
        messages: [...pair(1, 'Lost', '', 'FAILED'), ...pair(3, 'Cut off', '', 'INTERRUPTED')],
      }),
    )

    expect(await screen.findByText(/No reply: the model failed or did not answer in time/)).toBeInTheDocument()
    expect(screen.getByText('No reply: it was stopped, or the investigation ended, before the model answered.')).toBeInTheDocument()
  })

  it('labels a reply that stopped or failed part way, keeping its text', async () => {
    await renderApp(
      `/projects/${PROJECT}/incidents/${INCIDENT}`,
      chatBackend({
        initial: incident('INVESTIGATING', {}, 2),
        session: savedSession({ version: 2 }),
        messages: [...pair(1, 'Stop me', 'Half an answer', 'INTERRUPTED'), ...pair(3, 'Fail me', 'Some of it', 'FAILED')],
      }),
    )

    const stopped = (await screen.findByText('Half an answer')).closest('li')!
    expect(stopped).toHaveTextContent('Stopped before it finished.')
    const failed = screen.getByText('Some of it').closest('li')!
    expect(failed).toHaveTextContent('The reply failed before it finished. You can send again.')
  })

  it('shows the reply as it is written, without duplicating it once saved', async () => {
    let stream!: ReturnType<typeof eventStream>
    let save!: (content: string, status: InvestigationMessage['status']) => void
    const backend = chatBackend({
      initial: incident('INVESTIGATING', {}, 2),
      session: savedSession(),
      messages: pair(1, 'Why slow?', 'The database.'),
      streamSend: (_request, opened, saveReply) => {
        stream = opened
        save = saveReply
      },
    })
    await renderApp(`/projects/${PROJECT}/incidents/${INCIDENT}`, backend)

    const area = await screen.findByRole('region', { name: 'Investigation' })
    expect(await within(area).findByLabelText('Show the reply as it is written')).toBeChecked()
    await userEvent.type(await within(area).findByLabelText('Message'), 'What next?')
    await userEvent.click(within(area).getByRole('button', { name: 'Send' }))

    expect(await within(area).findByText('Waiting for the first words…')).toBeInTheDocument()
    expect(within(area).getByRole('button', { name: 'Stop' })).toBeInTheDocument()
    await act(async () => stream.write('event: delta\ndata: {"text":"<b>Check</b> the "}\n\n'))
    expect(await within(area).findByText('<b>Check</b> the')).toBeInTheDocument()
    await act(async () => stream.write('event: delta\ndata: {"text":"pool."}\n\n'))
    expect(await within(area).findByText('<b>Check</b> the pool.')).toBeInTheDocument()
    expect(within(area).getByRole('button', { name: 'Send' })).toBeDisabled()

    await act(async () => {
      save('<b>Check</b> the pool.', 'COMPLETE')
      stream.write('event: done\ndata: {}\n\n')
      stream.close()
    })

    await waitFor(() => expect(within(area).queryByRole('button', { name: 'Stop' })).not.toBeInTheDocument())
    expect(within(area).getAllByText('<b>Check</b> the pool.')).toHaveLength(1)
    expect(within(area).getAllByRole('listitem', { name: 'Reply' })).toHaveLength(2)
    expect(within(area).getByLabelText('Message')).toHaveValue('')
    expect(backend.sends[0]!.headers.Accept).toContain('text/event-stream')
  })

  it('shows a streamed reply once while the saved conversation reloads before the incident', async () => {
    let gate: Promise<void> | null = null
    let open = () => {}
    const backend = chatBackend({
      initial: incident('INVESTIGATING', {}, 2),
      session: savedSession(),
      messages: pair(1, 'Why slow?', 'The database.'),
      incidentGate: () => gate ?? Promise.resolve(),
    })
    await renderApp(`/projects/${PROJECT}/incidents/${INCIDENT}`, backend)

    const area = await screen.findByRole('region', { name: 'Investigation' })
    await userEvent.type(await within(area).findByLabelText('Message'), 'What next?')
    gate = new Promise((resolve) => (open = resolve))
    const reloads = backend.calls('GET', `${sessionsPath}/${SESSION}/messages`).length
    await userEvent.click(within(area).getByRole('button', { name: 'Send' }))

    // The conversation is already reloaded with the saved reply; the incident is not yet.
    await waitFor(() => expect(backend.calls('GET', `${sessionsPath}/${SESSION}/messages`).length).toBeGreaterThan(reloads))
    await act(async () => {})
    expect(within(area).getAllByText('Answer to: What next?')).toHaveLength(1)
    expect(within(area).getAllByText('What next?')).toHaveLength(1)

    gate = null
    await act(async () => open())
    await waitFor(() => expect(within(area).getAllByRole('listitem', { name: 'Reply' })).toHaveLength(2))
    expect(within(area).getAllByText('Answer to: What next?')).toHaveLength(1)
  })

  it('formats saved replies in a read-only session and keeps user messages as typed', async () => {
    const backend = chatBackend({
      initial: incident('RESOLVED', { canSendInvestigationMessage: false }, 3),
      session: savedSession(),
      messages: [
        ...pair(1, 'Check **SQL**\n  and   spacing', '### 核心问题诊断\n\nRun `SELECT 1`.'),
        ...pair(3, 'Stop', '## Partial **cause**', 'INTERRUPTED'),
        ...pair(5, 'Fail', '- half a *list*', 'FAILED'),
      ],
    })
    await renderApp(`/projects/${PROJECT}/incidents/${INCIDENT}`, backend)

    const area = await screen.findByRole('region', { name: 'Investigation' })
    expect(await within(area).findByRole('heading', { level: 3, name: '核心问题诊断' })).toBeInTheDocument()
    expect(within(area).getByText('SELECT 1').tagName).toBe('CODE')
    const question = within(area).getAllByRole('listitem', { name: 'Message from You' })[0]!
    expect(question.querySelector('p')!.textContent).toBe('Check **SQL**\n  and   spacing')
    expect(question.querySelector('strong')).toBeNull()
    expect(within(area).getByRole('heading', { level: 2, name: 'Partial cause' }).closest('li')).toHaveTextContent('Stopped before it finished.')
    expect(within(area).getByText('list').tagName).toBe('EM')
    expect(backend.sends).toHaveLength(0)
  })

  it('formats a streamed reply as it arrives and the same way once saved', async () => {
    let stream!: ReturnType<typeof eventStream>
    let save!: (content: string, status: InvestigationMessage['status']) => void
    const backend = chatBackend({
      initial: incident('INVESTIGATING', {}, 2),
      session: savedSession(),
      streamSend: (_request, opened, saveReply) => {
        stream = opened
        save = saveReply
      },
    })
    await renderApp(`/projects/${PROJECT}/incidents/${INCIDENT}`, backend)

    const area = await screen.findByRole('region', { name: 'Investigation' })
    await userEvent.type(await within(area).findByLabelText('Message'), 'Why **slow**?')
    await userEvent.click(within(area).getByRole('button', { name: 'Send' }))
    await act(async () => stream.write('event: delta\ndata: {"text":"## Cause\\n\\nThe **pool"}\n\n'))

    expect(await within(area).findByRole('heading', { level: 2, name: 'Cause' })).toBeInTheDocument()
    expect(within(area).getByText('The **pool')).toBeInTheDocument()
    expect(within(area).getByRole('listitem', { name: 'Message from You' })).toHaveTextContent('Why **slow**?')

    await act(async () => stream.write('event: delta\ndata: {"text":"** is full."}\n\n'))
    expect(await within(area).findByText('pool')).toHaveProperty('tagName', 'STRONG')

    await act(async () => {
      save('## Cause\n\nThe **pool** is full.', 'COMPLETE')
      stream.write('event: done\ndata: {}\n\n')
      stream.close()
    })

    await waitFor(() => expect(within(area).queryByRole('button', { name: 'Stop' })).not.toBeInTheDocument())
    expect(within(area).getAllByRole('heading', { level: 2, name: 'Cause' })).toHaveLength(1)
    expect(within(area).getByText('pool').tagName).toBe('STRONG')
  })

  it('stops the reply, keeps the saved part, and lets the investigator send again', async () => {
    let stream!: ReturnType<typeof eventStream>
    const backend = chatBackend({
      initial: incident('INVESTIGATING', {}, 2),
      session: savedSession(),
      messages: pair(1, 'Why slow?', 'The database.'),
      streamSend: (request, opened, save) => {
        stream = opened
        opened.write('event: delta\ndata: {"text":"Half an "}\n\n')
        save('Half an ', 'PENDING')
        request.signal?.addEventListener('abort', () => save('Half an ', 'INTERRUPTED'))
      },
    })
    await renderApp(`/projects/${PROJECT}/incidents/${INCIDENT}`, backend)

    const area = await screen.findByRole('region', { name: 'Investigation' })
    await userEvent.type(await within(area).findByLabelText('Message'), 'Stop me')
    await userEvent.click(within(area).getByRole('button', { name: 'Send' }))
    expect(await within(area).findByText('Half an')).toBeInTheDocument()

    await userEvent.click(within(area).getByRole('button', { name: 'Stop' }))

    expect(await within(area).findByText('Stopped before it finished.')).toBeInTheDocument()
    expect(within(area).queryByRole('alert')).not.toBeInTheDocument()
    await act(async () => stream.write('event: delta\ndata: {"text":"late text"}\n\n'))
    expect(within(area).queryByText(/late text/)).not.toBeInTheDocument()
    expect(within(area).getByLabelText('Message')).toHaveValue('')

    await userEvent.type(within(area).getByLabelText('Message'), 'Again')
    expect(within(area).getByRole('button', { name: 'Send' })).toBeEnabled()
  })

  it('ends the stream with the server error and shows the saved outcome', async () => {
    const backend = chatBackend({
      initial: incident('INVESTIGATING', {}, 2),
      session: savedSession(),
      messages: pair(1, 'Why slow?', 'The database.'),
      streamSend: (_request, stream, save) => {
        stream.write('event: delta\ndata: {"text":"Still "}\n\n')
        save('Still ', 'FAILED')
        stream.write('event: error\ndata: {"code":"MODEL_TIMEOUT","message":"The model timed out.","requestId":"r-1"}\n\n')
        stream.close()
      },
    })
    await renderApp(`/projects/${PROJECT}/incidents/${INCIDENT}`, backend)

    const area = await screen.findByRole('region', { name: 'Investigation' })
    await userEvent.type(await within(area).findByLabelText('Message'), 'What next?')
    await userEvent.click(within(area).getByRole('button', { name: 'Send' }))

    expect(await within(area).findByRole('alert')).toHaveTextContent('The model did not answer in time. You can send again.')
    expect(await within(area).findByText('The reply failed before it finished. You can send again.')).toBeInTheDocument()
    expect(within(area).getByLabelText('Message')).toHaveValue('What next?')
  })

  it('waits for the whole reply when the investigator turns streaming off', async () => {
    const backend = chatBackend({ initial: incident('INVESTIGATING', {}, 2), session: savedSession(), messages: pair(1, 'Why slow?', 'The database.') })
    await renderApp(`/projects/${PROJECT}/incidents/${INCIDENT}`, backend)

    const area = await screen.findByRole('region', { name: 'Investigation' })
    await userEvent.click(await within(area).findByLabelText('Show the reply as it is written'))
    await userEvent.type(within(area).getByLabelText('Message'), 'What next?')
    await userEvent.click(within(area).getByRole('button', { name: 'Send' }))

    expect(await within(area).findByText('Answer to: What next?')).toBeInTheDocument()
    expect(backend.sends[0]!.headers.Accept).toBe('application/json')
  })

  it('clears the live reply and the conversation when access is lost', async () => {
    let lose!: () => void
    const backend = chatBackend({
      initial: incident('INVESTIGATING', {}, 2),
      session: savedSession(),
      messages: pair(1, 'Why slow?', 'The database.'),
      streamSend: (_request, stream, save) => {
        stream.write('event: delta\ndata: {"text":"Secret partial"}\n\n')
        lose = () => {
          save('Secret partial', 'INTERRUPTED')
          stream.write('event: error\ndata: {"code":"REPLY_INTERRUPTED","message":"The reply was interrupted.","requestId":"r-2"}\n\n')
          stream.close()
        }
      },
    })
    await renderApp(`/projects/${PROJECT}/incidents/${INCIDENT}`, backend)

    const area = await screen.findByRole('region', { name: 'Investigation' })
    await userEvent.type(await within(area).findByLabelText('Message'), 'What next?')
    await userEvent.click(within(area).getByRole('button', { name: 'Send' }))
    expect(await within(area).findByText('Secret partial')).toBeInTheDocument()

    backend.revoke()
    await act(async () => lose())

    expect(await within(workspace()).findByText('Only the investigator and project owners can read this conversation.')).toBeInTheDocument()
    expect(screen.queryByText('Secret partial')).not.toBeInTheDocument()
    expect(screen.queryByText('The database.')).not.toBeInTheDocument()
  })

  it("lets a project owner read a teammate's conversation without a way to send", async () => {
    await renderApp(
      `/projects/${PROJECT}/incidents/${INCIDENT}`,
      chatBackend({
        initial: { ...incident('INVESTIGATING', { canSendInvestigationMessage: false }, 2), investigator: BOB },
        session: savedSession({ createdBy: BOB }),
        messages: pair(1, 'Why slow?', 'The database.'),
      }),
    )

    expect(await screen.findByText('The database.')).toBeInTheDocument()
    expect(screen.getByRole('listitem', { name: 'Message from Bob Li' })).toBeInTheDocument()
    expect(screen.queryByLabelText('Message')).not.toBeInTheDocument()
  })

  it('keeps a resolved conversation read-only', async () => {
    await renderApp(
      `/projects/${PROJECT}/incidents/${INCIDENT}`,
      chatBackend({ initial: incident('RESOLVED', {}, 3), session: savedSession(), messages: pair(1, 'Why slow?', 'The database.') }),
    )

    expect(await screen.findByText('The database.')).toBeInTheDocument()
    expect(screen.getByText('The conversation is read-only while the incident is Resolved.')).toBeInTheDocument()
    expect(screen.queryByLabelText('Message')).not.toBeInTheDocument()
  })

  it('keeps the history of a removed model readable and offers no Send', async () => {
    await renderApp(
      `/projects/${PROJECT}/incidents/${INCIDENT}`,
      chatBackend({
        initial: incident('INVESTIGATING', {}, 2),
        session: savedSession({ modelId: 'retired-model', modelAvailable: false }),
        messages: pair(1, 'Why slow?', 'The database.'),
      }),
    )

    expect(await screen.findByText('The database.')).toBeInTheDocument()
    expect(screen.getByRole('status')).toHaveTextContent('This model is no longer available.')
    expect(screen.queryByRole('button', { name: 'Send' })).not.toBeInTheDocument()
  })

  it('reloads the saved conversation when the reply is lost, keeping the draft', async () => {
    const backend = chatBackend({
      initial: incident('INVESTIGATING', {}, 2),
      session: savedSession(),
      messages: pair(1, 'Why slow?', 'The database.'),
      failSend: () => Promise.reject(new TypeError('Failed to fetch')),
    })
    await renderApp(`/projects/${PROJECT}/incidents/${INCIDENT}`, backend)

    const area = await screen.findByRole('region', { name: 'Investigation' })
    await userEvent.type(await within(area).findByLabelText('Message'), 'What next?')
    const readsBefore = backend.calls('GET', `${sessionsPath}/${SESSION}/messages`).length
    await userEvent.click(within(area).getByRole('button', { name: 'Send' }))

    expect(await within(area).findByRole('alert')).toHaveTextContent('The reply did not arrive.')
    expect(backend.calls('GET', `${sessionsPath}/${SESSION}/messages`).length).toBeGreaterThan(readsBefore)
    expect(within(area).getByLabelText('Message')).toHaveValue('What next?')
    expect(backend.sends).toHaveLength(1)
  })

  it('shows a reader without history access no conversation and makes no request for one', async () => {
    const backend = chatBackend({ initial: incident('INVESTIGATING', { canViewInvestigationHistory: false, canSendInvestigationMessage: false }, 2) })
    await renderApp(`/projects/${PROJECT}/incidents/${INCIDENT}`, backend)

    expect(await screen.findByText('Only the investigator and project owners can read this conversation.')).toBeInTheDocument()
    expect(backend.calls('GET', `${sessionsPath}/default`)).toHaveLength(0)
  })
})

describe('Investigation sessions', () => {
  const investigating = () => incident('INVESTIGATING', {}, 2)
  const chatPath = `/projects/${PROJECT}/incidents/${INCIDENT}`

  it('creates a New Chat with its own model and title, and opens it empty', async () => {
    const backend = chatBackend({ initial: investigating(), session: savedSession(), messages: pair(1, 'Why slow?', 'The database.') })
    await renderApp(chatPath, backend)

    const area = await screen.findByRole('region', { name: 'Investigation' })
    expect(await within(area).findByText('The database.')).toBeInTheDocument()
    await userEvent.click(within(area).getByRole('button', { name: 'New Chat' }))

    const dialog = await screen.findByRole('dialog', { name: 'New Chat' })
    await userEvent.selectOptions(await within(dialog).findByLabelText('Model'), 'hosted-chat')
    await userEvent.type(within(dialog).getByLabelText('Title (optional)'), '  Lock waits ')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Create chat' }))

    expect(await within(area).findByRole('heading', { name: 'Lock waits' })).toBeInTheDocument()
    expect(within(area).queryByText('The database.')).not.toBeInTheDocument()
    expect(within(area).getByLabelText('Chat')).toHaveValue(NEW_SESSION)
    expect(within(area).getByLabelText('Model')).toHaveValue('hosted-chat')
    expect(backend.edits[0]!.body).toEqual({ modelId: 'hosted-chat', title: 'Lock waits' })
    expect(backend.sends).toHaveLength(0)

    await userEvent.selectOptions(within(area).getByLabelText('Chat'), SESSION)
    expect(await within(area).findByText('The database.')).toBeInTheDocument()
  })

  it('opens the chat named in the link, and offers the default when it is not found', async () => {
    const other = savedSession({ id: NEW_SESSION, title: 'Lock waits', isDefault: false, modelId: 'hosted-chat' })
    await renderApp(`${chatPath}?sessionId=${NEW_SESSION}`, chatBackend({ initial: investigating(), session: savedSession(), others: [other] }))

    const area = await screen.findByRole('region', { name: 'Investigation' })
    expect(await within(area).findByRole('heading', { name: 'Lock waits' })).toBeInTheDocument()
    expect(within(area).getByLabelText('Model')).toHaveValue('hosted-chat')
  })

  it('says a linked chat from elsewhere was not found and opens the default instead', async () => {
    await renderApp(
      `${chatPath}?sessionId=0193e4b8-dead-7d5e-b3f1-2a4c6e8d0f12`,
      chatBackend({ initial: investigating(), session: savedSession(), messages: pair(1, 'Why slow?', 'The database.') }),
    )

    const area = await screen.findByRole('region', { name: 'Investigation' })
    expect(await within(area).findByText('This chat was not found in this incident.')).toBeInTheDocument()
    await userEvent.click(within(area).getByRole('button', { name: 'Open the default chat' }))
    expect(await within(area).findByText('The database.')).toBeInTheDocument()
  })

  it('tells chats with the same title apart by creation time and the end of the ID', () => {
    const one = savedSession({ id: '0193e4b8-0000-7000-8000-000000aaaaaa', title: 'New Chat' })
    const two = savedSession({ id: '0193e4b8-0000-7000-8000-000000bbbbbb', title: 'New Chat' })
    const three = savedSession({ id: '0193e4b8-0000-7000-8000-000000cccccc', title: 'Locks' })

    const labels = sessionLabels([one, two, three])

    expect(labels.get(one.id)).toMatch(/^New Chat · .+ · aaaaaa$/)
    expect(labels.get(two.id)).toMatch(/· bbbbbb$/)
    expect(labels.get(three.id)).toBe('Locks')
  })

  it('renames a chat in place, and a conflict reloads it', async () => {
    const backend = chatBackend({ initial: investigating(), session: savedSession() })
    await renderApp(chatPath, backend)

    const area = await screen.findByRole('region', { name: 'Investigation' })
    await userEvent.click(await within(area).findByRole('button', { name: 'Rename Investigation' }))
    const title = within(area).getByLabelText('Chat title')
    await userEvent.clear(title)
    await userEvent.type(title, 'Pool exhaustion')
    await userEvent.click(within(area).getByRole('button', { name: 'Save' }))

    expect(await within(area).findByRole('heading', { name: 'Pool exhaustion' })).toBeInTheDocument()
    expect(backend.edits[0]!.body).toEqual({ version: 1, title: 'Pool exhaustion' })
    expect(within(area).getByLabelText('Model')).toHaveValue('local-gemma')
  })

  it('changes the model for later turns and keeps the earlier labels', async () => {
    const backend = chatBackend({ initial: investigating(), session: savedSession(), messages: pair(1, 'Why slow?', 'The database.') })
    await renderApp(chatPath, backend)

    const area = await screen.findByRole('region', { name: 'Investigation' })
    const change = await within(area).findByRole('button', { name: 'Change model' })
    expect(change).toBeDisabled()
    await within(area).findByRole('option', { name: 'Hosted Chat' })
    await userEvent.selectOptions(within(area).getByLabelText('Model'), 'hosted-chat')
    await userEvent.click(change)

    await waitFor(() => expect(backend.edits[0]!.body).toEqual({ version: 1, modelId: 'hosted-chat' }))
    await waitFor(() => expect(within(area).getByRole('button', { name: 'Change model' })).toBeDisabled())
    expect(within(area).getByText('Reply from local-gemma')).toBeInTheDocument()
    expect(backend.sends).toHaveLength(0)
  })

  it('shows an unavailable model by ID until the investigator picks another', async () => {
    await renderApp(chatPath, chatBackend({ initial: investigating(), session: savedSession({ modelId: 'retired-model', modelAvailable: false }) }))

    const area = await screen.findByRole('region', { name: 'Investigation' })
    const model = await within(area).findByLabelText('Model')
    await waitFor(() => expect(within(model).getByRole('option', { name: 'No longer available (retired-model)' })).toBeInTheDocument())
    expect(model).toHaveValue('retired-model')
    expect(within(area).getByRole('status')).toHaveTextContent('Choose another model to keep chatting')
  })

  it('lets a project owner switch between a teammate\'s chats without editing them', async () => {
    const other = savedSession({ id: NEW_SESSION, title: 'Lock waits', isDefault: false, createdBy: BOB })
    await renderApp(
      chatPath,
      chatBackend({
        initial: { ...incident('INVESTIGATING', { canSendInvestigationMessage: false }, 2), investigator: BOB },
        session: savedSession({ createdBy: BOB }),
        others: [other],
      }),
    )

    const area = await screen.findByRole('region', { name: 'Investigation' })
    await userEvent.selectOptions(await within(area).findByLabelText('Chat'), NEW_SESSION)
    expect(await within(area).findByRole('heading', { name: 'Lock waits' })).toBeInTheDocument()
    expect(within(area).queryByRole('button', { name: 'New Chat' })).not.toBeInTheDocument()
    expect(within(area).queryByRole('button', { name: /Rename/ })).not.toBeInTheDocument()
    expect(within(area).queryByRole('button', { name: 'Change model' })).not.toBeInTheDocument()
  })

  it('keeps chats navigable but read-only once resolved', async () => {
    const other = savedSession({ id: NEW_SESSION, title: 'Lock waits', isDefault: false })
    await renderApp(chatPath, chatBackend({ initial: incident('RESOLVED', {}, 3), session: savedSession(), others: [other] }))

    const area = await screen.findByRole('region', { name: 'Investigation' })
    await userEvent.selectOptions(await within(area).findByLabelText('Chat'), NEW_SESSION)
    expect(await within(area).findByRole('heading', { name: 'Lock waits' })).toBeInTheDocument()
    expect(within(area).queryByRole('button', { name: 'New Chat' })).not.toBeInTheDocument()
    expect(within(area).queryByRole('button', { name: /Rename/ })).not.toBeInTheDocument()
    expect(within(area).getByText('The conversation is read-only while the incident is Resolved.')).toBeInTheDocument()
  })

  it('keeps the investigator in the chat while a reply streams in', async () => {
    let stream!: ReturnType<typeof eventStream>
    const other = savedSession({ id: NEW_SESSION, title: 'Lock waits', isDefault: false })
    await renderApp(
      chatPath,
      chatBackend({ initial: investigating(), session: savedSession(), others: [other], streamSend: (_request, opened) => (stream = opened) }),
    )

    const area = await screen.findByRole('region', { name: 'Investigation' })
    await userEvent.type(await within(area).findByLabelText('Message'), 'What next?')
    await userEvent.click(within(area).getByRole('button', { name: 'Send' }))
    expect(await within(area).findByText('Waiting for the first words…')).toBeInTheDocument()

    expect(within(area).getByLabelText('Chat')).toBeDisabled()
    expect(within(area).getByRole('button', { name: 'New Chat' })).toBeDisabled()
    expect(within(area).getByRole('button', { name: 'Change model' })).toBeDisabled()
    expect(within(area).getByText('Finish or stop the reply to change chats.')).toBeInTheDocument()
    await act(async () => stream.close())
  })
})

describe('Investigation session isolation', () => {
  const chatPath = `/projects/${PROJECT}/incidents/${INCIDENT}`
  const lockWaits = () => savedSession({ id: NEW_SESSION, title: 'Lock waits', isDefault: false })
  const turnStreamingOff = async (area: HTMLElement) => userEvent.click(await within(area).findByLabelText('Show the reply as it is written'))

  it('opens a chat that is still loading with an empty composer', async () => {
    const gate = deferred<void>()
    const backend = chatBackend({
      initial: incident('INVESTIGATING', {}, 2),
      session: savedSession(),
      messages: pair(1, 'Why slow?', 'The database.'),
      others: [lockWaits()],
      sessionGate: (id) => (id === NEW_SESSION ? gate.promise : undefined),
    })
    await renderApp(chatPath, backend)

    const area = await screen.findByRole('region', { name: 'Investigation' })
    await userEvent.type(await within(area).findByLabelText('Message'), 'Draft for the default chat')
    await userEvent.selectOptions(within(area).getByLabelText('Chat'), NEW_SESSION)
    expect(await within(area).findByText('Loading the conversation…')).toBeInTheDocument()

    await act(async () => gate.resolve())

    expect(await within(area).findByRole('heading', { name: 'Lock waits' })).toBeInTheDocument()
    expect(within(area).getByLabelText('Message')).toHaveValue('')
    expect(backend.sends).toHaveLength(0)
  })

  it("does not show one chat's error when a cached chat opens", async () => {
    const backend = chatBackend({
      initial: incident('INVESTIGATING', {}, 2),
      session: savedSession(),
      messages: pair(1, 'Why slow?', 'The database.'),
      others: [lockWaits()],
      failSend: () => apiError(504, 'MODEL_TIMEOUT', 'The model timed out.'),
    })
    await renderApp(`${chatPath}?sessionId=${NEW_SESSION}`, backend)

    const area = await screen.findByRole('region', { name: 'Investigation' })
    expect(await within(area).findByRole('heading', { name: 'Lock waits' })).toBeInTheDocument()
    await userEvent.selectOptions(within(area).getByLabelText('Chat'), SESSION)
    expect(await within(area).findByText('The database.')).toBeInTheDocument()
    await userEvent.type(within(area).getByLabelText('Message'), 'What next?')
    await userEvent.click(within(area).getByRole('button', { name: 'Send' }))
    expect(await within(area).findByRole('alert')).toHaveTextContent('The model did not answer in time.')

    await userEvent.selectOptions(within(area).getByLabelText('Chat'), NEW_SESSION)

    expect(within(area).getByRole('heading', { name: 'Lock waits' })).toBeInTheDocument()
    expect(within(area).queryByRole('alert')).not.toBeInTheDocument()
    expect(within(area).getByLabelText('Message')).toHaveValue('')
  })

  it('keeps both chat controls disabled until a non-streamed Send finishes', async () => {
    const held = deferred<void>()
    const backend = chatBackend({
      initial: incident('INVESTIGATING', {}, 2),
      session: savedSession(),
      others: [lockWaits()],
      failSend: async () => {
        await held.promise
        return null
      },
    })
    await renderApp(chatPath, backend)

    const area = await screen.findByRole('region', { name: 'Investigation' })
    await turnStreamingOff(area)
    await userEvent.type(within(area).getByLabelText('Message'), 'What next?')
    await userEvent.click(within(area).getByRole('button', { name: 'Send' }))

    await waitFor(() => expect(backend.sends).toHaveLength(1))
    expect(within(area).getByLabelText('Chat')).toBeDisabled()
    expect(within(area).getByRole('button', { name: 'New Chat' })).toBeDisabled()
    expect(within(area).getByText('Finish or stop the reply to change chats.')).toBeInTheDocument()

    await act(async () => held.resolve())

    expect(await within(area).findByText('Answer to: What next?')).toBeInTheDocument()
    await waitFor(() => expect(within(area).getByLabelText('Chat')).toBeEnabled())
    expect(within(area).getByRole('button', { name: 'New Chat' })).toBeEnabled()
  })

  it('keeps both chat controls disabled while a reply streams and frees them once Stop completes', async () => {
    const backend = chatBackend({
      initial: incident('INVESTIGATING', {}, 2),
      session: savedSession(),
      others: [lockWaits()],
      streamSend: (request, stream, save) => {
        stream.write('event: delta\ndata: {"text":"Half an "}\n\n')
        save('Half an ', 'PENDING')
        request.signal?.addEventListener('abort', () => save('Half an ', 'INTERRUPTED'))
      },
    })
    await renderApp(chatPath, backend)

    const area = await screen.findByRole('region', { name: 'Investigation' })
    await userEvent.type(await within(area).findByLabelText('Message'), 'Stop me')
    await userEvent.click(within(area).getByRole('button', { name: 'Send' }))
    expect(await within(area).findByText('Half an')).toBeInTheDocument()
    expect(within(area).getByLabelText('Chat')).toBeDisabled()
    expect(within(area).getByRole('button', { name: 'New Chat' })).toBeDisabled()

    await userEvent.click(within(area).getByRole('button', { name: 'Stop' }))

    expect(await within(area).findByText('Stopped before it finished.')).toBeInTheDocument()
    await waitFor(() => expect(within(area).getByLabelText('Chat')).toBeEnabled())
    expect(within(area).getByRole('button', { name: 'New Chat' })).toBeEnabled()
  })

  it("keeps a new draft in another chat when a late non-streamed Send succeeds", async () => {
    const held = deferred<void>()
    const backend = chatBackend({
      initial: incident('INVESTIGATING', {}, 2),
      session: savedSession(),
      others: [lockWaits()],
      failSend: async () => {
        await held.promise
        return null
      },
    })
    const { router } = await renderApp(chatPath, backend)

    const area = await screen.findByRole('region', { name: 'Investigation' })
    await turnStreamingOff(area)
    await userEvent.type(within(area).getByLabelText('Message'), 'What next?')
    await userEvent.click(within(area).getByRole('button', { name: 'Send' }))
    await waitFor(() => expect(backend.sends).toHaveLength(1))

    await act(async () => router.navigate(`${chatPath}?sessionId=${NEW_SESSION}`))
    expect(await within(area).findByRole('heading', { name: 'Lock waits' })).toBeInTheDocument()
    expect(within(area).getByLabelText('Message')).toHaveValue('')
    expect(within(area).getByLabelText('Chat')).toBeEnabled()
    await userEvent.type(within(area).getByLabelText('Message'), 'Draft for Lock waits')
    const reads = backend.calls('GET', `${sessionsPath}/${NEW_SESSION}`).length

    await act(async () => held.resolve())

    // The Send's reload reaches the chat shown, so its outcome has been handled.
    await waitFor(() => expect(backend.calls('GET', `${sessionsPath}/${NEW_SESSION}`).length).toBeGreaterThan(reads))
    await act(async () => {})
    expect(within(area).getByLabelText('Message')).toHaveValue('Draft for Lock waits')
    expect(within(area).queryByText('Answer to: What next?')).not.toBeInTheDocument()

    await userEvent.selectOptions(within(area).getByLabelText('Chat'), SESSION)
    expect(await within(area).findByText('Answer to: What next?')).toBeInTheDocument()
    expect(backend.sends).toHaveLength(1)
  })

  it("leaves another chat's draft and error state alone when a late Send fails", async () => {
    const held = deferred<void>()
    const backend = chatBackend({
      initial: incident('INVESTIGATING', {}, 2),
      session: savedSession(),
      others: [lockWaits()],
      failSend: async () => {
        await held.promise
        return apiError(504, 'MODEL_TIMEOUT', 'The model timed out.')
      },
    })
    const { router } = await renderApp(chatPath, backend)

    const area = await screen.findByRole('region', { name: 'Investigation' })
    await turnStreamingOff(area)
    await userEvent.type(within(area).getByLabelText('Message'), 'What next?')
    await userEvent.click(within(area).getByRole('button', { name: 'Send' }))
    await waitFor(() => expect(backend.sends).toHaveLength(1))

    await act(async () => router.navigate(`${chatPath}?sessionId=${NEW_SESSION}`))
    expect(await within(area).findByRole('heading', { name: 'Lock waits' })).toBeInTheDocument()
    await userEvent.type(within(area).getByLabelText('Message'), 'Draft for Lock waits')
    const reads = backend.calls('GET', `${sessionsPath}/${NEW_SESSION}`).length

    await act(async () => held.resolve())

    await waitFor(() => expect(backend.calls('GET', `${sessionsPath}/${NEW_SESSION}`).length).toBeGreaterThan(reads))
    await act(async () => {})
    expect(within(area).getByLabelText('Message')).toHaveValue('Draft for Lock waits')
    expect(within(area).queryByRole('alert')).not.toBeInTheDocument()
    expect(backend.sends).toHaveLength(1)
  })

  it('keeps the draft for a retry when a non-streamed first Send times out after creating the default chat', async () => {
    const backend = chatBackend({ initial: incident('OPEN'), timesOutAfterSaving: true })
    await renderApp(chatPath, backend)

    const area = await screen.findByRole('region', { name: 'Investigation' })
    await turnStreamingOff(area)
    await userEvent.selectOptions(await within(area).findByLabelText('Model'), 'local-gemma')
    await userEvent.type(within(area).getByLabelText('Message'), 'Why slow?')
    await userEvent.click(within(area).getByRole('button', { name: 'Send and Start Investigation' }))

    expect(await within(workspace()).findByText(/No reply: the model failed/)).toBeInTheDocument()
    expect(within(workspace()).getByRole('alert')).toHaveTextContent('The model did not answer in time.')
    expect(within(workspace()).getByLabelText('Message')).toHaveValue('Why slow?')
    await waitFor(() => expect(within(workspace()).getByRole('button', { name: 'Send' })).toBeEnabled())
    expect(backend.sends).toHaveLength(1)

    await userEvent.click(within(workspace()).getByRole('button', { name: 'Send' }))

    expect(await within(workspace()).findByText('Answer to: Why slow?')).toBeInTheDocument()
    expect(backend.sends.map((send) => send.body)).toEqual([
      { modelId: 'local-gemma', prompt: 'Why slow?', incidentVersion: 1 },
      { prompt: 'Why slow?', version: 1 },
    ])
  })
})

describe('Investigation session refresh', () => {
  const chatPath = `/projects/${PROJECT}/incidents/${INCIDENT}`
  const investigating = () => incident('INVESTIGATING', {}, 2)
  const lockWaits = () => savedSession({ id: NEW_SESSION, title: 'Lock waits', isDefault: false })
  const unavailable = () => apiError(503, 'SERVICE_UNAVAILABLE', 'The service is unavailable.')

  it('opens a newly created chat while the previous chat history is still reloading', async () => {
    let isHolding = false
    const history = deferred<void>()
    const list = deferred<void>()
    const backend = chatBackend({
      initial: investigating(),
      session: savedSession(),
      messages: pair(1, 'Why slow?', 'The database.'),
      messagesGate: () => (isHolding ? history.promise : undefined),
      listGate: () => (isHolding ? list.promise : undefined),
    })
    await renderApp(chatPath, backend)

    const area = await screen.findByRole('region', { name: 'Investigation' })
    expect(await within(area).findByText('The database.')).toBeInTheDocument()
    isHolding = true
    await userEvent.click(within(area).getByRole('button', { name: 'New Chat' }))
    const dialog = await screen.findByRole('dialog', { name: 'New Chat' })
    await userEvent.selectOptions(await within(dialog).findByLabelText('Model'), 'hosted-chat')
    await userEvent.type(within(dialog).getByLabelText('Title (optional)'), 'Lock waits')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Create chat' }))

    expect(await within(area).findByRole('heading', { name: 'Lock waits' })).toBeInTheDocument()
    expect(screen.queryByRole('dialog', { name: 'New Chat' })).not.toBeInTheDocument()
    expect(within(area).getByLabelText('Chat')).toHaveValue(NEW_SESSION)
    expect(backend.edits).toHaveLength(1)

    await act(async () => {
      history.resolve()
      list.resolve()
    })
  })

  it('closes the rename editor while the list of chats is still reloading', async () => {
    let isHolding = false
    const list = deferred<void>()
    const backend = chatBackend({ initial: investigating(), session: savedSession(), listGate: () => (isHolding ? list.promise : undefined) })
    await renderApp(chatPath, backend)

    const area = await screen.findByRole('region', { name: 'Investigation' })
    await userEvent.click(await within(area).findByRole('button', { name: 'Rename Investigation' }))
    const title = within(area).getByLabelText('Chat title')
    await userEvent.clear(title)
    await userEvent.type(title, 'Pool exhaustion')
    const reads = backend.calls('GET', sessionsPath).length
    isHolding = true
    await userEvent.click(within(area).getByRole('button', { name: 'Save' }))

    expect(await within(area).findByRole('heading', { name: 'Pool exhaustion' })).toBeInTheDocument()
    expect(within(area).queryByLabelText('Chat title')).not.toBeInTheDocument()
    expect(within(within(area).getByLabelText('Chat')).getByRole('option', { name: 'Pool exhaustion' })).toBeInTheDocument()
    expect(backend.calls('GET', sessionsPath).length).toBeGreaterThan(reads)

    await act(async () => list.resolve())
  })

  it('keeps a changed model and version when an older read of the chat arrives later', async () => {
    let isHolding = false
    const stale = deferred<void>()
    const backend = chatBackend({
      initial: investigating(),
      session: savedSession(),
      others: [lockWaits()],
      sessionGate: (id) => (isHolding && id === SESSION ? stale.promise : undefined),
    })
    await renderApp(`${chatPath}?sessionId=${SESSION}`, backend)

    const area = await screen.findByRole('region', { name: 'Investigation' })
    expect(await within(area).findByRole('heading', { name: 'Investigation', level: 4 })).toBeInTheDocument()
    await userEvent.selectOptions(within(area).getByLabelText('Chat'), NEW_SESSION)
    expect(await within(area).findByRole('heading', { name: 'Lock waits' })).toBeInTheDocument()
    const reads = backend.calls('GET', `${sessionsPath}/${SESSION}`).length
    isHolding = true
    // Back to the cached chat: it shows at once and is read again in the background.
    await userEvent.selectOptions(within(area).getByLabelText('Chat'), SESSION)
    expect(await within(area).findByRole('heading', { name: 'Investigation', level: 4 })).toBeInTheDocument()
    await waitFor(() => expect(backend.calls('GET', `${sessionsPath}/${SESSION}`).length).toBeGreaterThan(reads))

    await within(area).findByRole('option', { name: 'Hosted Chat' })
    await userEvent.selectOptions(within(area).getByLabelText('Model'), 'hosted-chat')
    await userEvent.click(within(area).getByRole('button', { name: 'Change model' }))
    await waitFor(() => expect(within(area).getByRole('button', { name: 'Change model' })).toBeDisabled())
    await act(async () => stale.resolve())
    await act(async () => {})

    expect(within(area).getByLabelText('Model')).toHaveValue('hosted-chat')
    expect(within(area).getByRole('button', { name: 'Change model' })).toBeDisabled()
    await userEvent.click(within(area).getByRole('button', { name: 'Rename Investigation' }))
    await userEvent.type(within(area).getByLabelText('Chat title'), ' 2')
    await userEvent.click(within(area).getByRole('button', { name: 'Save' }))
    expect(await within(area).findByRole('heading', { name: 'Investigation 2' })).toBeInTheDocument()
    expect(backend.edits.map((edit) => edit.body)).toEqual([
      { version: 1, modelId: 'hosted-chat' },
      { version: 2, title: 'Investigation 2' },
    ])
  })

  it('offers a retry instead of an empty list when the chats first fail to load', async () => {
    let isFailing = true
    const backend = chatBackend({
      initial: investigating(),
      session: savedSession(),
      messages: pair(1, 'Why slow?', 'The database.'),
      failList: () => (isFailing ? unavailable() : null),
    })
    await renderApp(chatPath, backend)

    const area = await screen.findByRole('region', { name: 'Investigation' })
    expect(await within(area).findByText("We couldn't load the chats")).toBeInTheDocument()
    expect(within(area).queryByLabelText('Chat')).not.toBeInTheDocument()
    expect(await within(area).findByText('The database.')).toBeInTheDocument()

    isFailing = false
    await userEvent.click(within(area).getByRole('button', { name: 'Try again' }))

    expect(await within(area).findByLabelText('Chat')).toHaveValue(SESSION)
    expect(within(area).queryByText("We couldn't load the chats")).not.toBeInTheDocument()
  })

  it('keeps the conversation readable when a list reload fails, and a retry restores the selector', async () => {
    let isFailing = false
    const backend = chatBackend({
      initial: investigating(),
      session: savedSession(),
      messages: pair(1, 'Why slow?', 'The database.'),
      failList: () => (isFailing ? unavailable() : null),
    })
    await renderApp(chatPath, backend)

    const area = await screen.findByRole('region', { name: 'Investigation' })
    expect(await within(area).findByLabelText('Chat')).toHaveValue(SESSION)
    isFailing = true
    await userEvent.click(within(area).getByRole('button', { name: 'Rename Investigation' }))
    await userEvent.type(within(area).getByLabelText('Chat title'), ' 2')
    await userEvent.click(within(area).getByRole('button', { name: 'Save' }))

    expect(await within(area).findByText("We couldn't load the chats")).toBeInTheDocument()
    expect(within(area).queryByLabelText('Chat')).not.toBeInTheDocument()
    expect(within(area).getByRole('heading', { name: 'Investigation 2' })).toBeInTheDocument()
    expect(within(area).getByText('The database.')).toBeInTheDocument()
    expect(within(area).getByLabelText('Message')).toBeEnabled()

    isFailing = false
    await userEvent.click(within(area).getByRole('button', { name: 'Try again' }))

    const selector = await within(area).findByLabelText('Chat')
    expect(selector).toHaveValue(SESSION)
    expect(within(selector).getByRole('option', { name: 'Investigation 2' })).toBeInTheDocument()
  })

  it.each([
    ['completion', { content: 'The pool is exhausted.', status: 'COMPLETE' }, 'The pool is exhausted.'],
    ['failure', { content: '', status: 'FAILED' }, /No reply: the model failed/],
    ['interruption', { content: '', status: 'INTERRUPTED' }, /No reply: it was stopped/],
  ] as const)('shows the saved %s of a pending reply without another Send', async (_outcome, saved, shown) => {
    const backend = chatBackend({ initial: investigating(), session: savedSession(), messages: pair(1, 'Why slow?', '', 'PENDING') })
    await renderApp(chatPath, backend)

    const area = await screen.findByRole('region', { name: 'Investigation' })
    const check = await within(area).findByRole('button', { name: 'Check for the reply' })
    expect(within(area).getByLabelText('Message')).toBeDisabled()
    backend.updateMessage('m2', saved)
    await userEvent.click(check)

    expect(await within(area).findByText(shown)).toBeInTheDocument()
    expect(within(area).queryByRole('button', { name: 'Check for the reply' })).not.toBeInTheDocument()
    expect(backend.sends).toHaveLength(0)
  })

  it('releases the composer after an expired reply is checked while the investigator can still send', async () => {
    const backend = chatBackend({ initial: investigating(), session: savedSession(), messages: pair(1, 'Why slow?', '', 'PENDING') })
    await renderApp(chatPath, backend)

    const area = await screen.findByRole('region', { name: 'Investigation' })
    const check = await within(area).findByRole('button', { name: 'Check for the reply' })
    backend.updateMessage('m2', { status: 'FAILED' })
    await userEvent.click(check)

    expect(await within(area).findByText(/No reply: the model failed/)).toBeInTheDocument()
    await waitFor(() => expect(within(area).getByLabelText('Message')).toBeEnabled())
    await userEvent.type(within(area).getByLabelText('Message'), 'Try again')
    expect(within(area).getByRole('button', { name: 'Send' })).toBeEnabled()
  })

  it('keeps the composer closed after an expired reply when the investigator can no longer send', async () => {
    let isHolding = false
    const incidentRead = deferred<void>()
    const backend = chatBackend({
      initial: investigating(),
      session: savedSession(),
      messages: pair(1, 'Why slow?', '', 'PENDING'),
      incidentGate: () => (isHolding ? incidentRead.promise : Promise.resolve()),
    })
    await renderApp(chatPath, backend)

    const area = await screen.findByRole('region', { name: 'Investigation' })
    const check = await within(area).findByRole('button', { name: 'Check for the reply' })
    backend.updateMessage('m2', { status: 'FAILED' })
    backend.setIncident(incident('INVESTIGATING', { canSendInvestigationMessage: false }, 3))
    isHolding = true
    await userEvent.click(check)

    // The reply has ended, but Send waits for the incident to say who may still send.
    expect(await within(area).findByText(/No reply: the model failed/)).toBeInTheDocument()
    expect(within(area).getByLabelText('Message')).toBeDisabled()

    await act(async () => incidentRead.resolve())

    await waitFor(() => expect(within(area).queryByLabelText('Message')).not.toBeInTheDocument())
    expect(within(area).queryByRole('button', { name: 'Send' })).not.toBeInTheDocument()
    expect(backend.sends).toHaveLength(0)
  })
})

describe('Investigation logging', () => {
  it('logs Send and Stop with the chat, a cancelled reply and no prompt or reply text', async () => {
    const logs = captureLogs()
    const backend = chatBackend({
      initial: incident('INVESTIGATING', {}, 2),
      session: savedSession(),
      streamSend: (request, stream, save) => {
        stream.write('event: delta\ndata: {"text":"Rotate hunter2 now"}\n\n')
        save('Rotate hunter2 now', 'PENDING')
        request.signal?.addEventListener('abort', () => save('Rotate hunter2 now', 'INTERRUPTED'))
      },
    })
    await renderApp(`/projects/${PROJECT}/incidents/${INCIDENT}`, backend)

    const area = await screen.findByRole('region', { name: 'Investigation' })
    await userEvent.type(await within(area).findByLabelText('Message'), 'Is hunter2 the payroll password?')
    await userEvent.click(within(area).getByRole('button', { name: 'Send' }))
    expect(await within(area).findByText('Rotate hunter2 now')).toBeInTheDocument()
    expect(logs.events('reply.')).toEqual([])
    await userEvent.click(within(area).getByRole('button', { name: 'Stop' }))
    expect(await within(area).findByText('Stopped before it finished.')).toBeInTheDocument()

    const chat = { incidentId: INCIDENT, sessionId: SESSION }
    expect(logs.find('user.action', { action: 'send-message', streaming: true, ...chat })).toHaveLength(1)
    expect(logs.find('user.action', { action: 'stop-reply', ...chat })).toHaveLength(1)
    expect(logs.events('reply.')).toEqual(['reply.cancelled'])
    expect(logs.entries.filter((entry) => entry.level === 'error')).toEqual([])
    expect(logs.text()).not.toContain('hunter2')
  })
})
