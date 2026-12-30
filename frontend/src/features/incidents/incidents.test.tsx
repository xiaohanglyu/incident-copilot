import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import type { Grants } from '@/features/access/grants'
import { captureLogs } from '@/test/capture-logs'
import { renderApp } from '@/test/render-app'
import { alice, apiError, json, page, testBackend, type TestRequest } from '@/test/test-backend'
import type { Incident, IncidentEvent, IncidentStatus, TransitionAction } from './incident-api'

const PROJECT = 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa'
const INCIDENT = '0193e4b8-7c2a-7d5e-b3f1-2a4c6e8d0f12'
const BOB = { id: '22222222-2222-4222-8222-222222222222', displayName: 'Bob Li' }
const project = { id: PROJECT, name: 'Commerce', description: null, status: 'ACTIVE', createdBy: alice.id, createdAt: '2026-01-01T00:00:00Z', updatedAt: '2026-01-01T00:00:00Z' }
const base = `/api/v1/projects/${PROJECT}/incidents`

function grantsFor(role: string, permissions: string[]): Grants {
  return {
    roles: [{ role, projectId: PROJECT }],
    permissions: permissions.map((permission) => ({ permission, scope: 'PROJECT', projectId: PROJECT })),
  }
}

const onCall = grantsFor('ON_CALL_ENGINEER', ['VIEW_PROJECT', 'VIEW_INCIDENT', 'CREATE_INCIDENT'])
const stakeholder = grantsFor('STAKEHOLDER', ['VIEW_PROJECT', 'VIEW_INCIDENT'])

const CANCEL: TransitionAction = { name: 'CANCEL', targetStatus: 'CANCELLED', isReasonRequired: true, blockedBy: null }

const TRANSITIONS: Record<IncidentStatus, TransitionAction[]> = {
  OPEN: [{ name: 'START_INVESTIGATION', targetStatus: 'INVESTIGATING', isReasonRequired: false, blockedBy: null }, CANCEL],
  INVESTIGATING: [{ name: 'CONFIRM_RESOLUTION', targetStatus: 'RESOLVED', isReasonRequired: false, blockedBy: null }, CANCEL],
  RESOLVED: [
    { name: 'REOPEN', targetStatus: 'INVESTIGATING', isReasonRequired: true, blockedBy: null },
    { name: 'CLOSE', targetStatus: 'CLOSED', isReasonRequired: false, blockedBy: null },
  ],
  CLOSED: [],
  CANCELLED: [],
}

/** The investigation chat has its own tests; here the workspace shows no conversation. */
const WITHOUT_CHAT = { canViewInvestigationHistory: false, canSendInvestigationMessage: false }

function actionsFor(status: IncidentStatus): Incident['actions'] {
  return {
    canEditDetails: status === 'OPEN' || status === 'INVESTIGATING',
    transitions: TRANSITIONS[status],
    ...WITHOUT_CHAT,
  }
}

function incident(overrides: Partial<Incident> = {}): Incident {
  const status = overrides.status ?? 'OPEN'
  return {
    id: INCIDENT,
    incidentNumber: 'INC-0000-00JK-MNPV',
    projectId: PROJECT,
    title: 'Checkout returns 502',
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
    version: 1,
    actions: actionsFor(status),
    ...overrides,
  }
}

/** A project with one incident that changes as a backend would, recording every write. */
function incidentBackend({ grants = onCall, initial = incident() }: { grants?: Grants; initial?: Incident } = {}) {
  let current = initial
  const events: IncidentEvent[] = [
    { id: 'e1', version: 1, eventType: 'CREATED', actor: current.createdBy, previousStatus: null, newStatus: 'OPEN', reason: null, createdAt: current.createdAt },
  ]
  const writes: TestRequest[] = []
  const backend = testBackend({
    grants,
    handlers: {
      'GET /api/v1/projects': ({ search }) => page([project], search),
      [`GET /api/v1/projects/${PROJECT}`]: () => json(project),
      [`GET ${base}`]: ({ search }) => page([current], search),
      [`GET ${base}/${INCIDENT}`]: () => json(current),
      [`GET ${base}/${INCIDENT}/timeline`]: ({ search }) => page(events, search),
      [`PATCH ${base}/${INCIDENT}/status`]: (request) => {
        writes.push(request)
        const body = request.body as { status: IncidentStatus; version: number; reason?: string }
        if (body.version !== current.version) return apiError(409, 'INCIDENT_VERSION_CONFLICT', 'Someone else changed this incident.')
        const previous = current.status
        current = { ...current, status: body.status, version: current.version + 1, actions: actionsFor(body.status) }
        events.push({ id: `e${events.length + 1}`, version: current.version, eventType: 'STATUS_CHANGED', actor: current.investigator, previousStatus: previous, newStatus: body.status, reason: body.reason ?? null, createdAt: '2026-12-16T09:00:00Z' })
        return json(current)
      },
      [`PATCH ${base}/${INCIDENT}`]: (request) => {
        writes.push(request)
        const body = request.body as { title: string; version: number }
        if (body.version !== current.version) return apiError(409, 'INCIDENT_VERSION_CONFLICT', 'Someone else changed this incident.')
        current = { ...current, title: body.title, version: current.version + 1 }
        return json(current)
      },
      [`POST ${base}`]: (request) => {
        writes.push(request)
        current = incident({ title: (request.body as { title: string }).title })
        return json(current, 201)
      },
    },
  })
  return { ...backend, writes, current: () => current }
}

describe('Incident list', () => {
  it('lists incidents with their number, severity and status in words, and offers New Incident', async () => {
    await renderApp(`/projects/${PROJECT}/incidents`, incidentBackend())

    const list = await screen.findByRole('list', { name: 'Incidents' })
    expect(within(list).getByText('INC-0000-00JK-MNPV')).toBeInTheDocument()
    expect(within(list).getByText('Checkout returns 502')).toBeInTheDocument()
    expect(within(list).getByText('Open')).toBeInTheDocument()
    expect(within(list).getByText('SEV2')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'New Incident' })).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Incidents' })).toBeInTheDocument()
  })

  it('offers a stakeholder no way to report and shows them no incidents', async () => {
    const backend = testBackend({
      grants: stakeholder,
      handlers: {
        'GET /api/v1/projects': ({ search }) => page([project], search),
        [`GET /api/v1/projects/${PROJECT}`]: () => json(project),
        [`GET ${base}`]: ({ search }) => page([], search),
      },
    })
    await renderApp(`/projects/${PROJECT}/incidents`, backend)

    expect(await screen.findByText('No incidents yet')).toBeInTheDocument()
    expect(screen.queryByRole('link', { name: 'New Incident' })).not.toBeInTheDocument()
  })

  it('sends search and filters together, resets the page, and explains when nothing matches', async () => {
    const searches: URLSearchParams[] = []
    const backend = testBackend({
      grants: onCall,
      handlers: {
        'GET /api/v1/projects': ({ search }) => page([project], search),
        [`GET /api/v1/projects/${PROJECT}`]: () => json(project),
        [`GET ${base}`]: ({ search }) => {
          searches.push(search)
          return page(search.has('query') ? [] : [incident()], search)
        },
      },
    })
    await renderApp(`/projects/${PROJECT}/incidents?page=0`, backend)
    await screen.findByRole('list', { name: 'Incidents' })

    await userEvent.selectOptions(screen.getByLabelText('Status'), 'RESOLVED')
    await userEvent.selectOptions(screen.getByLabelText('Investigator'), 'Me')
    await userEvent.type(screen.getByLabelText('Search by incident number or title'), 'inc-0000')
    await userEvent.click(screen.getByRole('button', { name: 'Search' }))

    expect(await screen.findByText('No incidents match')).toBeInTheDocument()
    const last = searches.at(-1)!
    expect(Object.fromEntries(last)).toEqual({ page: '0', size: '10', status: 'RESOLVED', investigatorId: alice.id, query: 'inc-0000' })

    await userEvent.click(screen.getByRole('button', { name: 'Clear search and filters' }))
    expect(await screen.findByRole('list', { name: 'Incidents' })).toBeInTheDocument()
    expect(screen.getByLabelText('Search by incident number or title')).toHaveValue('')
  })

  it('shows a retryable error and recovers', async () => {
    let fail = true
    const backend = testBackend({
      grants: onCall,
      handlers: {
        'GET /api/v1/projects': ({ search }) => page([project], search),
        [`GET /api/v1/projects/${PROJECT}`]: () => json(project),
        [`GET ${base}`]: ({ search }) => (fail ? apiError(503, 'UNAVAILABLE', 'Try again later.') : page([incident()], search)),
      },
    })
    await renderApp(`/projects/${PROJECT}/incidents`, backend)

    expect(await screen.findByText('Try again later.')).toBeInTheDocument()
    fail = false
    await userEvent.click(screen.getByRole('button', { name: 'Try again' }))
    expect(await screen.findByRole('list', { name: 'Incidents' })).toBeInTheDocument()
  })
})

describe('New Incident', () => {
  it('explains missing fields next to them without sending anything', async () => {
    const backend = incidentBackend()
    await renderApp(`/projects/${PROJECT}/incidents/new`, backend)

    await userEvent.click(await screen.findByRole('button', { name: 'Report incident' }))

    expect(screen.getByLabelText('Title')).toHaveAccessibleDescription('Enter a title.')
    expect(screen.getByLabelText('Severity')).toHaveAccessibleDescription('Choose a severity.')
    expect(screen.getByLabelText('Description')).toHaveAccessibleDescription('Describe what is happening.')
    expect(backend.writes).toHaveLength(0)
  })

  it('reports without a service or time, then opens the incident', async () => {
    const backend = incidentBackend()
    const { router } = await renderApp(`/projects/${PROJECT}/incidents/new`, backend)

    await userEvent.type(await screen.findByLabelText('Title'), '  Search is slow ')
    await userEvent.selectOptions(screen.getByLabelText('Severity'), 'SEV3')
    await userEvent.type(screen.getByLabelText('Description'), 'p99 above 3s')
    await userEvent.click(screen.getByRole('button', { name: 'Report incident' }))

    expect(await screen.findByRole('heading', { name: 'Search is slow' })).toBeInTheDocument()
    expect(router.state.location.pathname).toBe(`/projects/${PROJECT}/incidents/${INCIDENT}`)
    expect(backend.writes[0]!.body).toEqual({
      title: 'Search is slow',
      description: 'p99 above 3s',
      severity: 'SEV3',
      affectedServices: [],
      symptoms: null,
      occurredAt: null,
      additionalContext: null,
    })
  })

  it('keeps what was typed when the server refuses it', async () => {
    const refusing = testBackend({
      grants: onCall,
      handlers: {
        'GET /api/v1/projects': ({ search }) => page([project], search),
        [`GET /api/v1/projects/${PROJECT}`]: () => json(project),
        [`POST ${base}`]: () => apiError(400, 'INVALID_REQUEST', 'title must be at most 200 characters.'),
      },
    })
    await renderApp(`/projects/${PROJECT}/incidents/new`, refusing)

    await userEvent.type(await screen.findByLabelText('Title'), 'Checkout errors')
    await userEvent.selectOptions(screen.getByLabelText('Severity'), 'SEV1')
    await userEvent.type(screen.getByLabelText('Description'), 'Payments fail')
    await userEvent.type(screen.getByLabelText('Affected services'), 'checkout, payments')
    await userEvent.click(screen.getByRole('button', { name: 'Report incident' }))

    expect(await screen.findByText('title must be at most 200 characters.')).toBeInTheDocument()
    expect(screen.getByLabelText('Title')).toHaveValue('Checkout errors')
    expect(screen.getByLabelText('Affected services')).toHaveValue('checkout, payments')
  })
})

describe('Incident workspace', () => {
  it('shows details, the investigator and the creation event, with the actions for OPEN', async () => {
    await renderApp(`/projects/${PROJECT}/incidents/${INCIDENT}`, incidentBackend())

    expect(await screen.findByRole('heading', { name: 'Checkout returns 502' })).toBeInTheDocument()
    expect(screen.getByText('The investigation has not started.')).toBeInTheDocument()
    const actions = screen.getByRole('group', { name: 'Incident actions' })
    expect(within(actions).getAllByRole('button').map((button) => button.textContent)).toEqual(['Edit', 'Start Investigation', 'Cancel Incident'])
    expect(within(await screen.findByRole('list', { name: 'Incident timeline' })).getByText('Reported the incident')).toBeInTheDocument()
    expect(screen.getAllByText('Unknown').length).toBeGreaterThan(0)
  })

  it('offers a reader no actions', async () => {
    const teammates = incident({ investigator: BOB, createdBy: BOB, actions: { canEditDetails: false, transitions: [], ...WITHOUT_CHAT } })
    await renderApp(`/projects/${PROJECT}/incidents/${INCIDENT}`, incidentBackend({ initial: teammates }))

    await screen.findByRole('heading', { name: 'Checkout returns 502' })
    expect(within(screen.getByRole('group', { name: 'Incident actions' })).queryByRole('button')).not.toBeInTheDocument()
    expect(screen.getAllByText('Bob Li').length).toBeGreaterThan(0)
  })

  it('starts the investigation and confirms resolution without a model, refreshing the timeline', async () => {
    const backend = incidentBackend()
    await renderApp(`/projects/${PROJECT}/incidents/${INCIDENT}`, backend)

    await userEvent.click(await screen.findByRole('button', { name: 'Start Investigation' }))
    await userEvent.click(within(screen.getByRole('dialog')).getByRole('button', { name: 'Start Investigation' }))
    expect(await screen.findByText('Changed status from Open to Investigating')).toBeInTheDocument()

    await userEvent.click(await screen.findByRole('button', { name: 'Confirm Resolution' }))
    expect(within(screen.getByRole('dialog')).getByText(/even if it recovered on its own/)).toBeInTheDocument()
    await userEvent.click(within(screen.getByRole('dialog')).getByRole('button', { name: 'Confirm Resolution' }))

    expect(await screen.findByText('Changed status from Investigating to Resolved')).toBeInTheDocument()
    expect(backend.writes.map((write) => write.body)).toEqual([
      { status: 'INVESTIGATING', version: 1 },
      { status: 'RESOLVED', version: 2 },
    ])
  })

  it('asks for a reason before reopening and sends nothing without one', async () => {
    const backend = incidentBackend({ initial: incident({ status: 'RESOLVED', version: 3 }) })
    await renderApp(`/projects/${PROJECT}/incidents/${INCIDENT}`, backend)

    await userEvent.click(await screen.findByRole('button', { name: 'Reopen' }))
    const dialog = screen.getByRole('dialog')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Reopen' }))
    expect(within(dialog).getByLabelText('Reason')).toHaveAccessibleDescription('Say why the incident needs more work.')
    expect(backend.writes).toHaveLength(0)

    await userEvent.type(within(dialog).getByLabelText('Reason'), 'Errors are back')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Reopen' }))

    expect(await screen.findByText('Reason: Errors are back')).toBeInTheDocument()
    expect(backend.writes[0]!.body).toEqual({ status: 'INVESTIGATING', version: 3, reason: 'Errors are back' })
  })

  it('cancels a false alarm only with a reason, and then offers nothing more', async () => {
    const backend = incidentBackend()
    await renderApp(`/projects/${PROJECT}/incidents/${INCIDENT}`, backend)

    await userEvent.click(await screen.findByRole('button', { name: 'Cancel Incident' }))
    const dialog = screen.getByRole('dialog')
    expect(within(dialog).getByText(/false alarm, a duplicate, or a report made by mistake/)).toBeInTheDocument()
    expect(within(dialog).getByText(/use Confirm Resolution instead/)).toBeInTheDocument()
    await userEvent.click(within(dialog).getByRole('button', { name: 'Cancel Incident' }))
    expect(within(dialog).getByLabelText('Reason')).toHaveAccessibleDescription(
      'Say why the incident is cancelled, such as a false alarm or a duplicate.',
    )
    expect(backend.writes).toHaveLength(0)

    await userEvent.type(within(dialog).getByLabelText('Reason'), 'False alarm: a test probe')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Cancel Incident' }))

    expect(await screen.findByText('Changed status from Open to Cancelled')).toBeInTheDocument()
    expect(screen.getByText('Reason: False alarm: a test probe')).toBeInTheDocument()
    expect(backend.writes[0]!.body).toEqual({ status: 'CANCELLED', version: 1, reason: 'False alarm: a test probe' })
    expect(within(screen.getByRole('group', { name: 'Incident actions' })).queryAllByRole('button')).toHaveLength(0)
    expect(screen.getByText(/The incident was cancelled/)).toBeInTheDocument()
  })

  it('keeps the incident when the cancel dialog is dismissed', async () => {
    const backend = incidentBackend({ initial: incident({ status: 'INVESTIGATING', version: 2 }) })
    await renderApp(`/projects/${PROJECT}/incidents/${INCIDENT}`, backend)

    await userEvent.click(await screen.findByRole('button', { name: 'Cancel Incident' }))
    await userEvent.click(within(screen.getByRole('dialog')).getByRole('button', { name: 'Keep incident' }))

    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    expect(backend.writes).toHaveLength(0)
    expect(screen.getByRole('button', { name: 'Confirm Resolution' })).toBeEnabled()
  })

  it('explains why Close is unavailable while a review is pending', async () => {
    const pending = incident({
      status: 'RESOLVED',
      actions: {
        canEditDetails: false,
        transitions: [TRANSITIONS.RESOLVED[0]!, { ...TRANSITIONS.RESOLVED[1]!, blockedBy: 'POSTMORTEM_REVIEW_REQUIRED' }],
        ...WITHOUT_CHAT,
      },
    })
    await renderApp(`/projects/${PROJECT}/incidents/${INCIDENT}`, incidentBackend({ initial: pending }))

    const close = await screen.findByRole('button', { name: 'Close' })
    expect(close).toBeDisabled()
    expect(close).toHaveAccessibleDescription(/once the postmortem for this resolution has been reviewed/)
    expect(screen.getByRole('button', { name: 'Reopen' })).toBeEnabled()
  })

  it('offers a reload when someone else changed the incident first', async () => {
    const backend = incidentBackend()
    await renderApp(`/projects/${PROJECT}/incidents/${INCIDENT}`, backend)
    await screen.findByRole('heading', { name: 'Checkout returns 502' })
    await userEvent.click(screen.getByRole('button', { name: 'Edit' }))
    // Someone else's change lands while the form is open.
    await backend.fetch(`${base}/${INCIDENT}`, { method: 'PATCH', body: JSON.stringify({ title: 'Renamed elsewhere', version: 1 }) })

    const title = within(screen.getByRole('dialog')).getByLabelText('Title')
    await userEvent.clear(title)
    await userEvent.type(title, 'My edit')
    await userEvent.click(within(screen.getByRole('dialog')).getByRole('button', { name: 'Save details' }))

    expect(await screen.findByText('Someone else changed this incident.')).toBeInTheDocument()
    expect(title).toHaveValue('My edit')
    await userEvent.click(screen.getByRole('button', { name: 'Reload incident' }))
    expect(await screen.findByRole('heading', { name: 'Renamed elsewhere' })).toBeInTheDocument()
  })

  it('shows not found for an incident outside the project and access denied when refused', async () => {
    const missing = testBackend({
      grants: onCall,
      handlers: {
        'GET /api/v1/projects': ({ search }) => page([project], search),
        [`GET ${base}/${INCIDENT}`]: () => apiError(404, 'INCIDENT_NOT_FOUND', 'Incident not found.'),
      },
    })
    await renderApp(`/projects/${PROJECT}/incidents/${INCIDENT}`, missing)
    expect(await screen.findByText('Incident not found')).toBeInTheDocument()
  })

  it('shows access denied when the server refuses the incident', async () => {
    const refused = testBackend({
      grants: stakeholder,
      handlers: {
        'GET /api/v1/projects': ({ search }) => page([project], search),
        [`GET ${base}/${INCIDENT}`]: () => apiError(403, 'FORBIDDEN', 'The request was refused.'),
      },
    })
    await renderApp(`/projects/${PROJECT}/incidents/${INCIDENT}`, refused)

    await waitFor(() => expect(screen.getByText("You don't have access to this page")).toBeInTheDocument())
  })
})

describe('Incident logging', () => {
  it('logs reporting an incident with its request start and completion, and none of what was typed', async () => {
    const logs = captureLogs()
    await renderApp(`/projects/${PROJECT}/incidents/new`, incidentBackend())

    await userEvent.type(await screen.findByLabelText('Title'), 'Payroll hunter2 outage')
    await userEvent.selectOptions(screen.getByLabelText('Severity'), 'SEV3')
    await userEvent.type(screen.getByLabelText('Description'), 'alice@example.com sees card 4111-1111')
    await userEvent.click(screen.getByRole('button', { name: 'Report incident' }))
    expect(await screen.findByRole('heading', { name: 'Payroll hunter2 outage' })).toBeInTheDocument()

    const operation = 'POST /api/v1/projects/{id}/incidents'
    expect(logs.find('user.action', { action: 'report-incident', projectId: PROJECT })).toHaveLength(1)
    expect(logs.find('request.started', { operation })).toHaveLength(1)
    expect(logs.find('request.completed', { operation, status: 201 })).toHaveLength(1)
    const reported = logs.events().indexOf('user.action')
    expect(logs.events().indexOf('request.started', reported)).toBeGreaterThan(reported)
    for (const secret of ['hunter2', 'alice@example.com', '4111-1111']) expect(logs.text()).not.toContain(secret)
  })

  it('logs an edit of the details, and none of what was typed', async () => {
    const logs = captureLogs()
    await renderApp(`/projects/${PROJECT}/incidents/${INCIDENT}`, incidentBackend())

    await userEvent.click(await screen.findByRole('button', { name: 'Edit' }))
    const title = within(screen.getByRole('dialog')).getByLabelText('Title')
    await userEvent.clear(title)
    await userEvent.type(title, 'Payroll hunter2 outage')
    await userEvent.click(within(screen.getByRole('dialog')).getByRole('button', { name: 'Save details' }))
    expect(await screen.findByRole('heading', { name: 'Payroll hunter2 outage' })).toBeInTheDocument()

    expect(logs.find('user.action', { action: 'edit-incident', projectId: PROJECT, incidentId: INCIDENT })).toHaveLength(1)
    expect(logs.text()).not.toContain('hunter2')
  })

  it('logs a status transition with both statuses and no note', async () => {
    const logs = captureLogs()
    await renderApp(`/projects/${PROJECT}/incidents/${INCIDENT}`, incidentBackend())

    await userEvent.click(await screen.findByRole('button', { name: 'Start Investigation' }))
    const dialog = screen.getByRole('dialog')
    await userEvent.type(within(dialog).getByLabelText('Note (optional)'), 'paged hunter2')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Start Investigation' }))
    expect(await screen.findByText('Changed status from Open to Investigating')).toBeInTheDocument()

    expect(
      logs.find('user.action', { action: 'transition-incident', incidentId: INCIDENT, fromStatus: 'OPEN', toStatus: 'INVESTIGATING' }),
    ).toHaveLength(1)
    expect(logs.find('request.completed', { operation: 'PATCH /api/v1/projects/{id}/incidents/{id}/status', status: 200 })).toHaveLength(1)
    expect(logs.text()).not.toContain('hunter2')
  })
})
