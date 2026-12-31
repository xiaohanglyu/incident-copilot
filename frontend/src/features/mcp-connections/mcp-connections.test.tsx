import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import type { Grants } from '@/features/access/grants'
import type { McpTemplate } from '@/features/mcp-templates/mcp-template-api'
import { captureLogs } from '@/test/capture-logs'
import { renderApp } from '@/test/render-app'
import { apiError, deferred, json, ownerOf, page, testBackend } from '@/test/test-backend'
import type { McpConnection, McpUpgradeProposal } from './mcp-connection-api'

const PROJECT = 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa'
const TEMPLATE = 'cccccccc-cccc-4ccc-8ccc-cccccccccccc'
const CONNECTION = 'dddddddd-dddd-4ddd-8ddd-dddddddddddd'
const TEMPLATES = `/api/v1/projects/${PROJECT}/mcp-templates`
const CONNECTIONS = `/api/v1/projects/${PROJECT}/mcp-connections`
const CONNECTION_PATH = `${CONNECTIONS}/${CONNECTION}`
const LIST_PAGE = `/projects/${PROJECT}/mcp-servers`
const CONNECTION_PAGE = `${LIST_PAGE}/${CONNECTION}`

const connectionOwner: Grants = {
  roles: ownerOf(PROJECT).roles,
  permissions: [...ownerOf(PROJECT).permissions, { permission: 'MANAGE_MCP_CONNECTIONS', scope: 'PROJECT', projectId: PROJECT }],
}

const template = (change: Partial<McpTemplate['latestVersion']> = {}): McpTemplate => ({
  id: TEMPLATE,
  name: 'GitHub',
  enabled: true,
  createdAt: '2026-01-01T00:00:00Z',
  updatedAt: '2026-01-01T00:00:00Z',
  latestVersion: {
    versionNumber: 1,
    description: 'Hosted GitHub.',
    transport: 'STREAMABLE_HTTP',
    defaultUrl: 'https://api.githubcopilot.com/mcp/readonly',
    authenticationType: 'BEARER_TOKEN',
    headers: [
      { name: 'X-MCP-Toolsets', defaultValue: 'repos', isSecret: false },
      { name: 'X-Team-Key', defaultValue: null, isSecret: true },
    ],
    createdBy: null,
    createdAt: '2026-01-01T00:00:00Z',
    ...change,
  },
})

const connection = (change: Partial<McpConnection> = {}): McpConnection => ({
  id: CONNECTION,
  name: 'Team GitHub',
  description: null,
  templateName: 'GitHub',
  templateVersionNumber: 1,
  availableVersionNumber: null,
  authenticationType: 'BEARER_TOKEN',
  url: 'https://mcp.example.com/mcp',
  apiKeyHeaderName: null,
  headers: [{ name: 'X-Team-Key', value: null, isSecret: true }],
  enabled: false,
  testResult: 'UNTESTED',
  testFailureDescription: null,
  testedAt: null,
  version: 1,
  ...change,
})

const passed = { testResult: 'SUCCESS', testedAt: '2026-01-02T00:00:00Z' } as const

type Handlers = NonNullable<Parameters<typeof testBackend>[0]>['handlers']

function connectionsBackend(handlers: Handlers = {}, grants = connectionOwner) {
  return testBackend({
    grants,
    handlers: {
      [`GET ${CONNECTIONS}`]: ({ search }) => page([connection()], search),
      [`GET ${CONNECTION_PATH}`]: () => json(connection()),
      [`GET ${TEMPLATES}`]: ({ search }) => page([template()], search),
      ...handlers,
    },
  })
}

const field = (name: string) => screen.getByLabelText(name)
const button = (name: string) => screen.getByRole('button', { name })
const settings = () => screen.getByRole('region', { name: 'Current settings' })

async function openDialog(name: string, handlers: Handlers) {
  const app = await renderApp(CONNECTION_PAGE, connectionsBackend(handlers))
  await userEvent.click(await screen.findByRole('button', { name }))
  return app
}

async function chooseTemplate(handlers: Handlers) {
  const app = await renderApp(LIST_PAGE, connectionsBackend(handlers))
  await userEvent.click(await screen.findByRole('button', { name: 'Add connection' }))
  await userEvent.selectOptions(await screen.findByRole('combobox', { name: 'Template' }), TEMPLATE)
  return app
}

describe('MCP servers list', () => {
  it('shows each connection with its template, versions, state and last test', async () => {
    const failed = connection({
      availableVersionNumber: 2,
      enabled: true,
      testResult: 'FAILED',
      testFailureDescription: 'The server rejected the credentials.',
      testedAt: '2026-01-02T00:00:00Z',
    })
    await renderApp(LIST_PAGE, connectionsBackend({ [`GET ${CONNECTIONS}`]: ({ search }) => page([failed], search) }))

    const row = (await screen.findByRole('link', { name: 'Team GitHub' })).closest('tr')!
    for (const text of ['GitHub', 'Version 2 available', 'Enabled', 'Test failed', 'The server rejected the credentials.']) {
      expect(within(row).getByText(text)).toBeInTheDocument()
    }
  })

  it('refuses those without the permission in this project before asking the backend', async () => {
    const backend = connectionsBackend({}, ownerOf(PROJECT))
    await renderApp(LIST_PAGE, backend)

    expect(await screen.findByText("You don't have access to this page")).toBeInTheDocument()
    expect(backend.calls('GET', CONNECTIONS)).toHaveLength(0)
  })

  it('shows an empty list and a failure that can be retried', async () => {
    let isBroken = true
    await renderApp(
      LIST_PAGE,
      connectionsBackend({
        [`GET ${CONNECTIONS}`]: ({ search }) => (isBroken ? apiError(500, 'INTERNAL_ERROR') : page([], search)),
      }),
    )

    await screen.findByText('Request ID:', { exact: false })
    isBroken = false
    await userEvent.click(button('Try again'))
    expect(await screen.findByText('No MCP connections yet')).toBeInTheDocument()
  })
})

describe('Adding an MCP connection', () => {
  it('starts from the template and sends the project’s own settings once', async () => {
    let sent: unknown
    const { backend, router } = await chooseTemplate({
      [`POST ${CONNECTIONS}`]: ({ body }) => {
        sent = body
        return json(connection(), 201)
      },
    })
    expect(field('Server URL')).toHaveValue('https://api.githubcopilot.com/mcp/readonly')
    expect(screen.getAllByLabelText('Header value')[0]).toHaveValue('repos')

    await userEvent.click(button('Create'))
    expect(field('Bearer token')).toHaveAccessibleDescription('Bearer token is required.')
    expect(screen.getAllByLabelText('Header value')[1]).toHaveAccessibleDescription('Enter a value, or remove this header.')
    expect(backend.calls('POST', CONNECTIONS)).toHaveLength(0)

    await userEvent.type(field('Bearer token'), 'synthetic-token')
    await userEvent.type(screen.getAllByLabelText('Header value')[1]!, 'synthetic-key')
    await userEvent.click(button('Create'))

    await waitFor(() => expect(router.state.location.pathname).toBe(CONNECTION_PAGE))
    expect(sent).toEqual({
      templateId: TEMPLATE,
      templateVersionNumber: 1,
      name: 'GitHub',
      description: null,
      url: 'https://api.githubcopilot.com/mcp/readonly',
      apiKeyHeaderName: null,
      headers: [
        { name: 'X-MCP-Toolsets', value: 'repos', isSecret: false },
        { name: 'X-Team-Key', value: 'synthetic-key', isSecret: true },
      ],
      credentials: { bearerToken: 'synthetic-token' },
    })
    expect(backend.calls('POST', CONNECTIONS)).toHaveLength(1)
  })

  it.each([
    ['API_KEY', { 'API key header': 'X-Key', 'API key': 'k' }, { apiKeyHeaderName: 'X-Key', credentials: { apiKey: 'k' } }],
    ['BASIC', { Username: 'ann', Password: 'pw' }, { apiKeyHeaderName: null, credentials: { username: 'ann', password: 'pw' } }],
    ['NONE', {}, { apiKeyHeaderName: null, credentials: null }],
  ] as const)('asks for what %s authentication needs', async (authenticationType, values, expected) => {
    let sent: unknown
    await chooseTemplate({
      [`GET ${TEMPLATES}`]: ({ search }) => page([template({ authenticationType, headers: [] })], search),
      [`POST ${CONNECTIONS}`]: ({ body }) => {
        sent = body
        return json(connection(), 201)
      },
    })
    for (const [name, value] of Object.entries(values)) await userEvent.type(field(name), value)
    await userEvent.click(button('Create'))

    await waitFor(() => expect(sent).toMatchObject(expected))
  })

  it('suggests no name when a connection already uses the name of the template', async () => {
    const { backend } = await chooseTemplate({
      [`GET ${CONNECTIONS}`]: ({ search }) => page([connection({ name: 'github' })], search),
    })
    expect(field('Name')).toHaveValue('')

    await userEvent.click(button('Create'))

    expect(field('Name')).toHaveAccessibleDescription('Enter a name.')
    expect(backend.calls('POST', CONNECTIONS)).toHaveLength(0)
  })

  it('offers the newer version when the chosen one was replaced', async () => {
    let current = template({ headers: [] })
    await chooseTemplate({
      [`GET ${TEMPLATES}`]: ({ search }) => page([current], search),
      [`POST ${CONNECTIONS}`]: () => apiError(409, 'MCP_TEMPLATE_VERSION_UNAVAILABLE', 'No longer available.'),
    })
    await userEvent.type(field('Bearer token'), 'synthetic-token')
    current = template({ versionNumber: 2, defaultUrl: 'https://new.example.com/mcp', headers: [] })
    await userEvent.click(button('Create'))
    await userEvent.click(await screen.findByRole('button', { name: 'Discard my changes and load the available version' }))

    await waitFor(() => expect(field('Server URL')).toHaveValue('https://new.example.com/mcp'))
    await waitFor(() => expect(screen.queryByRole('alert')).not.toBeInTheDocument())
  })

  it('says when no template is enabled', async () => {
    await renderApp(LIST_PAGE, connectionsBackend({ [`GET ${TEMPLATES}`]: ({ search }) => page([], search) }))
    await userEvent.click(await screen.findByRole('button', { name: 'Add connection' }))

    expect(await screen.findByText('No MCP templates are enabled')).toBeInTheDocument()
  })
})

describe('An MCP connection', () => {
  it('can be enabled only after a test passes', async () => {
    let sent: unknown
    await renderApp(
      CONNECTION_PAGE,
      connectionsBackend({
        [`POST ${CONNECTION_PATH}/test`]: () => json(connection(passed)),
        [`PATCH ${CONNECTION_PATH}/enabled`]: ({ body }) => {
          sent = body
          return json(connection({ ...passed, enabled: true, version: 2 }))
        },
      }),
    )
    expect(await screen.findByRole('button', { name: 'Enable' })).toBeDisabled()

    await userEvent.click(button('Test connection'))
    await waitFor(() => expect(button('Enable')).toBeEnabled())
    expect(within(settings()).getByText('Test passed')).toBeInTheDocument()

    await userEvent.click(button('Enable'))
    await userEvent.click(within(screen.getByRole('dialog')).getByRole('button', { name: 'Enable' }))
    expect(await screen.findByRole('button', { name: 'Disable' })).toBeInTheDocument()
    expect(sent).toEqual({ enabled: true })
  })

  it('shows why a retest failed and stays enabled', async () => {
    const active = connection({ ...passed, enabled: true })
    await openDialog('Test connection', {
      [`GET ${CONNECTION_PATH}`]: () => json(active),
      [`POST ${CONNECTION_PATH}/test`]: () => json({ ...active, testResult: 'FAILED', testFailureDescription: 'The server did not answer in time.' }),
    })

    await waitFor(() => expect(settings()).toHaveTextContent('The server did not answer in time.'))
    expect(within(settings()).getByText('Enabled')).toBeInTheDocument()
    expect(button('Disable')).toBeEnabled()
  })

  it('allows no other change while a test runs, and sends it once', async () => {
    const answer = deferred<Response>()
    const { backend } = await openDialog('Test connection', { [`POST ${CONNECTION_PATH}/test`]: () => answer.promise })

    expect(button('Testing…')).toBeDisabled()
    for (const name of ['Edit', 'Delete']) expect(button(name)).toBeDisabled()

    answer.resolve(json(connection(passed)))
    await waitFor(() => expect(button('Edit')).toBeEnabled())
    expect(backend.calls('POST', `${CONNECTION_PATH}/test`)).toHaveLength(1)
  })

  it('reloads the settings when a test result was discarded', async () => {
    let current = connection()
    await openDialog('Test connection', {
      [`GET ${CONNECTION_PATH}`]: () => json(current),
      [`POST ${CONNECTION_PATH}/test`]: () => {
        current = connection({ url: 'https://changed.example.com/mcp', version: 2 })
        return apiError(409, 'MCP_CONNECTION_SETTINGS_CHANGED', 'The settings changed during the test.')
      },
    })

    expect(await screen.findByRole('alert')).toHaveTextContent('The settings changed during the test.')
    await waitFor(() => expect(settings()).toHaveTextContent('https://changed.example.com/mcp'))
  })

  it('keeps stored secrets on an edit that leaves the URL alone', async () => {
    let sent: unknown
    await openDialog('Edit', {
      [`PUT ${CONNECTION_PATH}`]: ({ body }) => {
        sent = body
        return json(connection({ name: 'Renamed', version: 2 }))
      },
    })
    expect(field('Bearer token')).toHaveValue('')
    expect(field('Bearer token')).toHaveAccessibleDescription('Leave blank to keep the stored value.')
    await userEvent.clear(field('Name'))
    await userEvent.type(field('Name'), 'Renamed')
    await userEvent.click(button('Save'))

    await waitFor(() => expect(settings()).toHaveTextContent('Renamed'))
    expect(sent).toMatchObject({
      version: 1,
      name: 'Renamed',
      credentials: null,
      headers: [{ name: 'X-Team-Key', value: null, isSecret: true }],
    })
  })

  it('asks for every secret again when the URL changes', async () => {
    const { backend } = await openDialog('Edit', {})
    await userEvent.clear(field('Server URL'))
    await userEvent.type(field('Server URL'), 'https://other.example.com/mcp')
    await userEvent.click(button('Save'))

    expect(field('Bearer token')).toHaveAccessibleDescription('A new URL needs this value again. Bearer token is required.')
    expect(field('Header value')).toHaveAccessibleDescription(
      'A new URL needs this value again. Enter a value, or remove this header.',
    )
    expect(backend.calls('PUT', CONNECTION_PATH)).toHaveLength(0)
  })

  it('never shows a typed secret when its header stops being secret', async () => {
    await openDialog('Edit', {})
    await userEvent.type(field('Header value'), 'synthetic-key')
    await userEvent.click(screen.getByRole('checkbox', { name: 'Secret' }))

    expect(field('Header value')).toHaveValue('')
  })

  it('keeps a conflicting draft until the user loads the latest settings', async () => {
    let current = connection()
    await openDialog('Edit', {
      [`GET ${CONNECTION_PATH}`]: () => json(current),
      [`PUT ${CONNECTION_PATH}`]: () => apiError(409, 'MCP_CONNECTION_VERSION_CONFLICT', 'Someone else changed this connection.'),
    })
    await userEvent.type(field('Name'), ' mine')
    current = connection({ name: 'Theirs', version: 2 })
    await userEvent.click(button('Save'))

    expect(await screen.findByRole('alert')).toHaveTextContent('Someone else changed this connection.')
    expect(field('Name')).toHaveValue('Team GitHub mine')
    await userEvent.click(button('Discard my changes and load the latest settings'))
    await waitFor(() => expect(field('Name')).toHaveValue('Theirs'))
  })

  it('returns to the list after deleting a connection', async () => {
    let isDeleted = false
    const { router } = await openDialog('Delete', {
      [`GET ${CONNECTIONS}`]: ({ search }) => page(isDeleted ? [] : [connection()], search),
      [`DELETE ${CONNECTION_PATH}`]: () => {
        isDeleted = true
        return new Response(null, { status: 204 })
      },
    })
    expect(isDeleted).toBe(false)
    await userEvent.click(within(screen.getByRole('dialog')).getByRole('button', { name: 'Delete' }))

    expect(await screen.findByText('No MCP connections yet')).toBeInTheDocument()
    expect(router.state.location.pathname).toBe(LIST_PAGE)
  })

  it('says when a connection does not exist', async () => {
    await renderApp(
      CONNECTION_PAGE,
      connectionsBackend({ [`GET ${CONNECTION_PATH}`]: () => apiError(404, 'MCP_CONNECTION_NOT_FOUND', 'MCP connection not found.') }),
    )

    expect(await screen.findByRole('alert')).toHaveTextContent('MCP connection not found')
    expect(screen.getByRole('link', { name: 'Back to MCP servers' })).toBeInTheDocument()
  })

  it('never logs a secret', async () => {
    const logs = captureLogs()
    await openDialog('Edit', { [`PUT ${CONNECTION_PATH}`]: () => json(connection({ version: 2 })) })
    await userEvent.type(field('Bearer token'), 'synthetic-token')
    await userEvent.click(button('Save'))
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())

    expect(logs.text()).toContain('save-mcp-connection')
    expect(logs.text()).not.toContain('synthetic-token')
  })
})

describe('Upgrading an MCP connection', () => {
  const upgradable = connection({ ...passed, enabled: true, availableVersionNumber: 2 })
  const proposal = (change: Partial<McpUpgradeProposal> = {}): McpUpgradeProposal => ({
    version: 1,
    templateVersionNumber: 2,
    templateDescription: 'Adds toolsets.',
    url: 'https://mcp.example.com/mcp',
    authenticationType: 'BEARER_TOKEN',
    isCredentialEntryRequired: false,
    apiKeyHeaderName: null,
    headers: [
      { name: 'X-Team-Key', value: null, isSecret: true, hasStoredValue: true },
      { name: 'X-MCP-Toolsets', value: 'repos', isSecret: false, hasStoredValue: false },
    ],
    ...change,
  })
  const openUpgrade = (handlers: Handlers) =>
    openDialog('Upgrade to version 2', {
      [`GET ${CONNECTION_PATH}`]: () => json(upgradable),
      [`GET ${CONNECTION_PATH}/upgrade`]: () => json(proposal()),
      ...handlers,
    })

  it('sends the reviewed settings and keeps the connection enabled', async () => {
    let sent: unknown
    await openUpgrade({
      [`POST ${CONNECTION_PATH}/upgrade`]: ({ body }) => {
        sent = body
        return json({ ...upgradable, templateVersionNumber: 2, availableVersionNumber: null, version: 2 })
      },
    })
    expect(await screen.findByText('Version 1 → 2: Adds toolsets.')).toBeInTheDocument()
    expect(screen.queryByLabelText('Name')).not.toBeInTheDocument()
    await userEvent.click(button('Test and upgrade'))

    await waitFor(() => expect(settings()).toHaveTextContent('GitHub, version 2'))
    expect(within(settings()).getByText('Enabled')).toBeInTheDocument()
    expect(sent).toEqual({
      version: 1,
      templateVersionNumber: 2,
      url: 'https://mcp.example.com/mcp',
      apiKeyHeaderName: null,
      headers: [
        { name: 'X-Team-Key', value: null, isSecret: true },
        { name: 'X-MCP-Toolsets', value: 'repos', isSecret: false },
      ],
      credentials: null,
    })
  })

  it('asks for new credentials when the authentication type changes', async () => {
    const { backend } = await openUpgrade({
      [`GET ${CONNECTION_PATH}/upgrade`]: () => json(proposal({ authenticationType: 'BASIC', isCredentialEntryRequired: true })),
    })
    await userEvent.click(await screen.findByRole('button', { name: 'Test and upgrade' }))

    expect(field('Username')).toHaveAccessibleDescription('Username is required.')
    expect(field('Password')).toHaveAccessibleDescription('Password is required.')
    expect(backend.calls('POST', `${CONNECTION_PATH}/upgrade`)).toHaveLength(0)
  })

  it('shows a failed test and keeps the original connection and the draft', async () => {
    await openUpgrade({
      [`POST ${CONNECTION_PATH}/upgrade`]: () => apiError(422, 'MCP_UPGRADE_TEST_FAILED', 'The server rejected the credentials.'),
    })
    await userEvent.type(await screen.findByLabelText('Bearer token'), 'synthetic-token')
    await userEvent.click(button('Test and upgrade'))

    expect(await screen.findByRole('alert')).toHaveTextContent('The server rejected the credentials.')
    expect(field('Bearer token')).toHaveValue('synthetic-token')
    await userEvent.click(button('Cancel'))
    expect(settings()).toHaveTextContent('GitHub, version 1')
  })

  it('loads the version now available when the target was replaced', async () => {
    let current = proposal()
    await openUpgrade({
      [`GET ${CONNECTION_PATH}/upgrade`]: () => json(current),
      [`POST ${CONNECTION_PATH}/upgrade`]: () => apiError(409, 'MCP_TEMPLATE_VERSION_UNAVAILABLE', 'No longer available.'),
    })
    await screen.findByText('Version 1 → 2: Adds toolsets.')
    current = proposal({ templateVersionNumber: 3, templateDescription: null })
    await userEvent.click(button('Test and upgrade'))
    await userEvent.click(await screen.findByRole('button', { name: 'Discard my changes and load the available version' }))

    expect(await screen.findByText('Version 1 → 3')).toBeInTheDocument()
    await waitFor(() => expect(screen.queryByRole('alert')).not.toBeInTheDocument())
  })
})
