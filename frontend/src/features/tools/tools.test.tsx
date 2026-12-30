import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import type { Grants } from '@/features/access/grants'
import { captureLogs } from '@/test/capture-logs'
import { renderApp } from '@/test/render-app'
import { adminGrants, alice, apiError, json, page, testBackend, type TestRequest } from '@/test/test-backend'

const COMMERCE = 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa'
const BILLING = 'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb'
const projectOf = (id: string, name: string) => ({
  id,
  name,
  description: null,
  status: 'ACTIVE',
  createdBy: alice.id,
  createdAt: '2026-01-01T00:00:00Z',
  updatedAt: '2026-01-01T00:00:00Z',
})

const CONTINUE = { permission: 'CONTINUE_INVESTIGATION', target: 'CURRENT_INCIDENT' }
const VIEW = { permission: 'VIEW_INCIDENT', target: 'RETURNED_INCIDENTS' }
const tool = (name: string, available: boolean, schema: object, permissions = [CONTINUE]) => ({
  name,
  description: `Does ${name}.`,
  source: 'BUILT_IN',
  riskLevel: 'READ_ONLY',
  available,
  inputSchema: { type: 'object', additionalProperties: false, ...schema },
  requiredPermissions: permissions,
})
const calculate = tool('calculate', false, {
  properties: { expression: { type: 'string', description: 'For example 1 + 2.' } },
  required: ['expression'],
})
const convert = tool('convert_timestamp', true, {
  properties: { timestamp: { type: ['integer', 'string'] }, timeZone: { type: 'string' } },
  required: ['timestamp'],
})
const currentTime = tool('get_current_time', true, { properties: {} })
const timeline = tool(
  'get_incident_timeline',
  true,
  { properties: { incidentId: { type: 'string' }, page: { type: 'integer' }, size: { type: 'integer' } }, required: ['incidentId'] },
  [CONTINUE, VIEW],
)
const allTools = [calculate, convert, currentTime, timeline]
const availableTools = allTools.filter((candidate) => candidate.available)

const grant = (permission: string, scope: string, projectId: string | null) => ({ permission, scope, projectId })
const toolAdmin: Grants = {
  roles: adminGrants.roles,
  permissions: [...adminGrants.permissions, grant('VIEW_TOOL_REGISTRY', 'ALL', null), grant('VIEW_PROJECT_TOOLS', 'ALL', null)],
}
const projectRole = (role: string, projectId: string, permissions: [string, string][]) => ({
  roles: [{ role, projectId }],
  permissions: permissions.map(([permission, scope]) => grant(permission, scope, projectId)),
})
const owner = (projectId: string) =>
  projectRole('PROJECT_OWNER', projectId, [
    ['VIEW_PROJECT', 'PROJECT'],
    ['VIEW_INCIDENT', 'PROJECT'],
    ['VIEW_PROJECT_TOOLS', 'PROJECT'],
  ])
const stakeholder = (projectId: string) =>
  projectRole('STAKEHOLDER', projectId, [
    ['VIEW_PROJECT', 'PROJECT'],
    ['VIEW_INCIDENT', 'SHARED'],
  ])
const combine = (...all: Grants[]): Grants => ({
  roles: all.flatMap((grants) => grants.roles),
  permissions: all.flatMap((grants) => grants.permissions),
})

function toolsBackend(grants: Grants, projectTools: Record<string, (request: TestRequest) => Response | Promise<Response>> = {}) {
  return testBackend({
    grants,
    handlers: {
      'GET /api/v1/projects': ({ search }) => page([projectOf(COMMERCE, 'Commerce'), projectOf(BILLING, 'Billing')], search),
      'GET /api/v1/tools': ({ search }) => page(allTools, search),
      [`GET /api/v1/projects/${COMMERCE}/tools`]: ({ search }) => page(availableTools, search),
      [`GET /api/v1/projects/${BILLING}/tools`]: () => apiError(403, 'FORBIDDEN'),
      ...projectTools,
    },
  })
}

const table = () => screen.findByRole('table', { name: 'Tools' })
const rowOf = (name: string) => document.querySelector(`tr[data-tool="${name}"]`) as HTMLElement

describe('Tools', () => {
  it('shows an admin every tool with its source, risk level and availability', async () => {
    await renderApp('/admin/tools', toolsBackend(toolAdmin))

    await table()
    expect(screen.getByText('4 tools')).toBeInTheDocument()
    expect(within(rowOf('calculate')).getByText('Unavailable')).toBeInTheDocument()
    expect(within(rowOf('calculate')).getByText('Built-in')).toBeInTheDocument()
    expect(within(rowOf('calculate')).getByText('Read-only')).toBeInTheDocument()
    expect(within(rowOf('calculate')).getByText('Does calculate.')).toBeInTheDocument()
    expect(within(rowOf('convert_timestamp')).getByText('Available')).toBeInTheDocument()
    expect(screen.getAllByRole('link', { name: 'Tools' }).map((link) => link.getAttribute('href'))).toEqual(['/admin/tools'])
  })

  it('opens a tool’s inputs and permissions from the list', async () => {
    await renderApp(`/projects/${COMMERCE}/tools`, toolsBackend(owner(COMMERCE)))
    await table()

    const show = screen.getByRole('button', { name: 'Show inputs and permissions of convert_timestamp' })
    expect(show).toHaveAttribute('aria-expanded', 'false')
    await userEvent.click(show)

    const inputs = screen.getByRole('region', { name: 'Inputs of convert_timestamp' })
    expect(within(inputs).getByText('timestamp').parentElement).toHaveTextContent('timestamp integer or string, required')
    expect(within(inputs).getByText('timeZone').parentElement).toHaveTextContent('timeZone string, optional')
    const permissions = screen.getByRole('region', { name: 'Permissions of convert_timestamp' })
    expect(permissions).toHaveTextContent('CONTINUE_INVESTIGATION on the current incident')
    expect(permissions).not.toHaveTextContent('VIEW_INCIDENT')

    await userEvent.click(screen.getByRole('button', { name: 'Show inputs and permissions of get_incident_timeline' }))
    expect(screen.queryByRole('region', { name: 'Inputs of convert_timestamp' })).not.toBeInTheDocument()
    expect(screen.getByRole('region', { name: 'Permissions of get_incident_timeline' })).toHaveTextContent(
      'VIEW_INCIDENT on each returned incident',
    )

    await userEvent.click(screen.getByRole('button', { name: 'Show inputs and permissions of get_current_time' }))
    expect(screen.getByRole('region', { name: 'Inputs of get_current_time' })).toHaveTextContent('No inputs.')
  })

  it('shows a project owner only the project’s tools and no global Tools link', async () => {
    await renderApp(`/projects/${COMMERCE}/tools`, toolsBackend(owner(COMMERCE)))

    await table()
    expect(screen.getByText('3 tools')).toBeInTheDocument()
    expect(rowOf('calculate')).toBeNull()
    const links = screen.getAllByRole('link', { name: 'Tools' })
    expect(links.map((link) => link.getAttribute('href'))).toEqual([`/projects/${COMMERCE}/tools`])
  })

  it('refuses the global catalog to a project owner', async () => {
    const backend = toolsBackend(owner(COMMERCE))
    await renderApp('/admin/tools', backend)

    expect(await screen.findByText("You don't have access to this page")).toBeInTheDocument()
    expect(backend.calls('GET', '/api/v1/tools')).toHaveLength(0)
  })

  it('clears the previous project’s tools when switching to a project without access', async () => {
    const backend = toolsBackend(combine(owner(COMMERCE), stakeholder(BILLING)))
    const { router } = await renderApp(`/projects/${COMMERCE}/tools`, backend)
    await table()

    await router.navigate(`/projects/${BILLING}/tools`)

    expect(await screen.findByText("You don't have access to this page")).toBeInTheDocument()
    expect(screen.queryByRole('table', { name: 'Tools' })).not.toBeInTheDocument()
    expect(screen.queryByText('convert_timestamp')).not.toBeInTheDocument()
    expect(screen.queryByRole('link', { name: 'Tools' })).not.toBeInTheDocument()
    expect(backend.calls('GET', `/api/v1/projects/${BILLING}/tools`)).toHaveLength(0)
  })

  it('shows another project’s own tools, never the earlier ones, while they load', async () => {
    let release!: () => void
    const waiting = new Promise<void>((resolve) => (release = resolve))
    const backend = toolsBackend(combine(owner(COMMERCE), owner(BILLING)), {
      [`GET /api/v1/projects/${BILLING}/tools`]: async ({ search }) => {
        await waiting
        return page([currentTime], search)
      },
    })
    const { router } = await renderApp(`/projects/${COMMERCE}/tools`, backend)
    await table()
    expect(screen.getByText('convert_timestamp')).toBeInTheDocument()

    await router.navigate(`/projects/${BILLING}/tools`)
    expect(await screen.findByText('Loading tools…')).toBeInTheDocument()
    expect(screen.queryByText('convert_timestamp')).not.toBeInTheDocument()

    release()
    expect(await screen.findByText('1 tool')).toBeInTheDocument()
    expect(screen.queryByText('convert_timestamp')).not.toBeInTheDocument()
  })

  it('shows an empty list for a project without available tools', async () => {
    await renderApp(
      `/projects/${COMMERCE}/tools`,
      toolsBackend(owner(COMMERCE), { [`GET /api/v1/projects/${COMMERCE}/tools`]: ({ search }) => page([], search) }),
    )

    expect(await screen.findByText('No tools are available in this project')).toBeInTheDocument()
    expect(screen.queryByRole('table', { name: 'Tools' })).not.toBeInTheDocument()
  })

  it('shows access denied when the backend refuses a role removed since sign-in', async () => {
    await renderApp(
      `/projects/${COMMERCE}/tools`,
      toolsBackend(owner(COMMERCE), { [`GET /api/v1/projects/${COMMERCE}/tools`]: () => apiError(403, 'FORBIDDEN') }),
    )

    expect(await screen.findByText("You don't have access to this page")).toBeInTheDocument()
  })

  it('pages through the catalog', async () => {
    const many = Array.from({ length: 12 }, (_, index) => tool(`tool_${String(index).padStart(2, '0')}`, true, { properties: {} }))
    const backend = toolsBackend(toolAdmin, { 'GET /api/v1/tools': ({ search }) => page(many, search) })
    await renderApp('/admin/tools', backend)
    await table()
    expect(rowOf('tool_09')).not.toBeNull()

    await userEvent.click(screen.getByRole('button', { name: /next/i }))

    await waitFor(() => expect(rowOf('tool_10')).not.toBeNull())
    expect(rowOf('tool_00')).toBeNull()
    expect(backend.calls('GET', '/api/v1/tools').at(-1)![0]).toContain('page=1')
  })
})

describe('Manual tool tests', () => {
  const project = `/api/v1/projects/${COMMERCE}`
  const sessions = `${project}/incidents/current/investigation-sessions`
  const times = { createdAt: '2026-01-01T00:00:00Z', updatedAt: '2026-01-01T00:00:00Z' }
  const incident = {
    id: 'current', title: 'Payment delays', incidentNumber: 'INC-01', investigator: alice,
    status: 'INVESTIGATING', severity: 'SEV2', ...times,
  }

  async function openTest(handlers: Parameters<typeof toolsBackend>[1]) {
    const backend = toolsBackend(owner(COMMERCE), {
      [`GET ${project}`]: () => json(projectOf(COMMERCE, 'Commerce')),
      [`GET ${project}/incidents`]: ({ search }) => page([incident], search),
      [`GET ${sessions}`]: ({ search }) => page(['First', 'Second'].map((title) => ({
        id: title, title, incidentId: 'current', modelId: 'model', modelAvailable: true,
        createdBy: alice, isDefault: false, version: 1, ...times,
      })), search),
      ...handlers,
    })
    await renderApp(`/projects/${COMMERCE}/tools`, backend)
    await userEvent.click(await screen.findByRole('button', { name: 'Show inputs and permissions of convert_timestamp' }))
    await userEvent.click(screen.getByRole('button', { name: 'Test Tool' }))
    await userEvent.selectOptions(await screen.findByLabelText('Investigation incident'), 'current')
    return backend
  }

  it('explains when the incident has no session', async () => {
    await openTest({ [`GET ${sessions}`]: ({ search }) => page([], search) })
    expect(await screen.findByText(/This incident has no sessions/)).toBeVisible()
    expect(screen.queryByRole('button', { name: 'Run tool' })).not.toBeInTheDocument()
  })

  it('logs a test with its tool and session, and none of its inputs', async () => {
    const logs = captureLogs()
    await openTest({
      [`POST ${sessions}/First/tool-executions`]: () =>
        json({ toolName: 'convert_timestamp', executionId: 'one', status: 'SUCCEEDED', durationMs: 3, data: 'converted' }),
    })
    await userEvent.selectOptions(await screen.findByLabelText('Investigation session'), 'First')
    await userEvent.type(screen.getByRole('textbox', { name: /timestamp/ }), 'private-input')
    await userEvent.click(screen.getByRole('button', { name: 'Run tool' }))
    expect(await screen.findByText(/converted/)).toBeInTheDocument()

    expect(
      logs.find('user.action', { action: 'test-tool', projectId: COMMERCE, incidentId: 'current', sessionId: 'First', toolName: 'convert_timestamp' }),
    ).toHaveLength(1)
    expect(logs.text()).not.toContain('private-input')
  })

  it('submits once, clears the form and discards a late result after switching sessions', async () => {
    let finish!: (response: Response) => void
    const pending = new Promise<Response>((resolve) => { finish = resolve })
    const first = `${sessions}/First/tool-executions`
    const second = `${sessions}/Second/tool-executions`
    let submitted: unknown
    const backend = await openTest({
      [`POST ${first}`]: ({ body }) => { submitted = body; return pending },
      [`POST ${second}`]: () => apiError(400, 'INVALID_ARGUMENTS', 'Check the time zone.'),
    })
    const picker = await screen.findByLabelText('Investigation session')
    await userEvent.selectOptions(picker, 'First')
    await userEvent.type(screen.getByRole('textbox', { name: /timestamp/ }), '0')
    await userEvent.click(screen.getByRole('button', { name: 'Run tool' }))
    expect(await screen.findByRole('button', { name: 'Running…' })).toBeDisabled()
    expect(submitted).toEqual({ toolName: 'convert_timestamp', arguments: { timestamp: 0 } })
    expect(backend.calls('POST', first)).toHaveLength(1)

    await userEvent.selectOptions(picker, 'Second')
    expect(screen.getByRole('textbox', { name: /timestamp/ })).toHaveValue('')
    finish(json({ toolName: 'convert_timestamp', executionId: 'one', status: 'SUCCEEDED', durationMs: 3, data: 'stale' }))
    await userEvent.type(screen.getByRole('textbox', { name: /timestamp/ }), '2026-01-01T00:00:00Z')
    expect(screen.queryByText(/stale/)).not.toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Run tool' }))
    const failure = await screen.findByRole('alert')
    expect(failure).toHaveTextContent('Check the time zone.')
    expect(failure).toHaveTextContent('req-INVALID_ARGUMENTS')
    expect(backend.calls('POST', second)).toHaveLength(1)

    await userEvent.selectOptions(picker, 'First')
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
    expect(screen.getByRole('textbox', { name: /timestamp/ })).toHaveValue('')
  })
})
