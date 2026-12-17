import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import type { Grants } from '@/features/access/grants'
import type { Incident, IncidentStatus } from '@/features/incidents/incident-api'
import { renderApp } from '@/test/render-app'
import { alice, apiError, json, page, testBackend, type TestRequest } from '@/test/test-backend'
import type { InvestigationMessage, InvestigationSession } from './investigation-api'

const PROJECT = 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa'
const INCIDENT = '0193e4b8-7c2a-7d5e-b3f1-2a4c6e8d0f12'
const SESSION = '0193e4b8-9999-7d5e-b3f1-2a4c6e8d0f12'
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
  failSend?: (request: TestRequest) => Response | Promise<Response> | null
  /** Saves the pair and starts the investigation as the server does, then answers 504. */
  timesOutAfterSaving?: boolean
}

/** An incident with a conversation that behaves as the server does, recording every Send. */
function chatBackend({ initial, session = null, messages = [], failSend, timesOutAfterSaving = false }: ChatBackendOptions) {
  let current = initial
  let stored = session
  const saved = [...messages]
  const sends: TestRequest[] = []

  function answer(prompt: string, modelId: string) {
    const next = saved.length + 1
    saved.push(
      { id: `m${next}`, sequence: next, role: 'USER', content: prompt, status: 'COMPLETE', modelId: null, createdAt: '2026-12-16T10:00:00Z' },
      { id: `m${next + 1}`, sequence: next + 1, role: 'ASSISTANT', content: `Answer to: ${prompt}`, status: 'COMPLETE', modelId, createdAt: '2026-12-16T10:00:01Z' },
    )
    return json(saved.at(-1))
  }

  const backend = testBackend({
    grants: onCall,
    handlers: {
      'GET /api/v1/projects': ({ search }) => page([project], search),
      [`GET /api/v1/projects/${PROJECT}`]: () => json(project),
      [`GET /api/v1/projects/${PROJECT}/models`]: ({ search }) => page(MODELS, search),
      [`GET ${incidentPath}`]: () => json(current),
      [`GET ${incidentPath}/timeline`]: ({ search }) => page([], search),
      [`GET ${sessionsPath}/default`]: () => (stored ? json(stored) : new Response(null, { status: 204 })),
      [`GET ${sessionsPath}/${SESSION}/messages`]: ({ search }) => page([...saved].reverse(), search),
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
        return answer(body.prompt, body.modelId)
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
        return answer(body.prompt, stored.modelId)
      },
    },
  })
  return { ...backend, sends, current: () => current }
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
    expect(screen.getByText('No reply: the investigation ended before the model answered.')).toBeInTheDocument()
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
