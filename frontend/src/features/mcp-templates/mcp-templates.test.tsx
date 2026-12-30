import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import type { Grants } from '@/features/access/grants'
import { renderApp } from '@/test/render-app'
import { adminGrants, alice, apiError, deferred, json, ownerOf, page, testBackend } from '@/test/test-backend'
import type { McpTemplate, McpTemplateVersion } from './mcp-template-api'

const TEMPLATES = '/api/v1/mcp-templates'
const GITHUB = 'cccccccc-cccc-4ccc-8ccc-cccccccccccc'
const GITHUB_PATH = `${TEMPLATES}/${GITHUB}`

const templateAdmin: Grants = {
  roles: adminGrants.roles,
  permissions: [...adminGrants.permissions, { permission: 'MANAGE_TOOL_INTEGRATIONS', scope: 'ALL', projectId: null }],
}

const seeded: McpTemplateVersion = {
  versionNumber: 1,
  description: 'Hosted GitHub.',
  transport: 'STREAMABLE_HTTP',
  defaultUrl: 'https://api.githubcopilot.com/mcp/readonly',
  authenticationType: 'BEARER_TOKEN',
  headers: [],
  createdBy: null,
  createdAt: '2026-01-01T00:00:00Z',
}
const second: McpTemplateVersion = {
  ...seeded,
  versionNumber: 2,
  description: 'Repositories only.',
  headers: [
    { name: 'X-MCP-Toolsets', defaultValue: 'repos', isSecret: false },
    { name: 'X-Team-Key', defaultValue: null, isSecret: true },
  ],
  createdBy: { id: alice.id, displayName: 'Alice Chen' },
}

const github = (latestVersion = seeded, change: Partial<McpTemplate> = {}): McpTemplate => ({
  id: GITHUB,
  name: 'GitHub',
  enabled: true,
  createdAt: '2026-01-01T00:00:00Z',
  updatedAt: '2026-01-01T00:00:00Z',
  latestVersion,
  ...change,
})
const summaryOf = ({ latestVersion, ...template }: McpTemplate) => ({
  ...template,
  description: latestVersion.description,
  versionNumber: latestVersion.versionNumber,
  authenticationType: latestVersion.authenticationType,
})

type Handlers = NonNullable<Parameters<typeof testBackend>[0]>['handlers']

function templatesBackend(handlers: Handlers = {}, grants = templateAdmin) {
  return testBackend({
    grants,
    handlers: {
      [`GET ${TEMPLATES}`]: ({ search }) => page([summaryOf(github())], search),
      [`GET ${GITHUB_PATH}`]: () => json(github()),
      [`GET ${GITHUB_PATH}/versions`]: ({ search }) => page([seeded], search),
      ...handlers,
    },
  })
}

const field = (name: string) => screen.getByRole('textbox', { name })
const button = (name: string) => screen.getByRole('button', { name })

async function openEdit(handlers: Handlers) {
  const backend = templatesBackend(handlers)
  const app = await renderApp(`/admin/mcp-templates/${GITHUB}`, backend)
  await userEvent.click(await screen.findByRole('button', { name: 'Edit' }))
  return app
}

describe('MCP templates list', () => {
  it('shows an admin each template with its status, version and authentication', async () => {
    await renderApp('/admin/mcp-templates', templatesBackend())

    const row = (await screen.findByRole('link', { name: 'GitHub' })).closest('tr')!
    expect(within(row).getByText('Enabled')).toBeInTheDocument()
    expect(within(row).getByText('Bearer token')).toBeInTheDocument()
    expect(within(row).getByText('Hosted GitHub.')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'MCP Templates' })).toHaveAttribute('href', '/admin/mcp-templates')
  })

  it('refuses a project owner without asking the backend', async () => {
    const backend = templatesBackend({}, ownerOf('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa'))
    await renderApp('/admin/mcp-templates', backend)

    expect(await screen.findByText("You don't have access to this page")).toBeInTheDocument()
    expect(screen.queryByRole('link', { name: 'MCP Templates' })).not.toBeInTheDocument()
    expect(backend.calls('GET', TEMPLATES)).toHaveLength(0)
  })

  it('shows access denied when the backend refuses a role removed since sign-in', async () => {
    await renderApp('/admin/mcp-templates', templatesBackend({ [`GET ${TEMPLATES}`]: () => apiError(403, 'FORBIDDEN') }))

    expect(await screen.findByText("You don't have access to this page")).toBeInTheDocument()
  })

  it('says the list is loading until it arrives', async () => {
    const answer = deferred<Response>()
    await renderApp('/admin/mcp-templates', templatesBackend({ [`GET ${TEMPLATES}`]: () => answer.promise }))

    expect(await screen.findByText('Loading MCP templates…')).toBeInTheDocument()
    answer.resolve(page([summaryOf(github())], new URLSearchParams()))
    expect(await screen.findByRole('link', { name: 'GitHub' })).toBeInTheDocument()
    expect(screen.queryByText('Loading MCP templates…')).not.toBeInTheDocument()
  })

  it('shows an empty list and a failure that can be retried', async () => {
    let isBroken = true
    await renderApp(
      '/admin/mcp-templates',
      templatesBackend({
        [`GET ${TEMPLATES}`]: ({ search }) => (isBroken ? apiError(500, 'INTERNAL_ERROR') : page([], search)),
      }),
    )

    await screen.findByText('Request ID:', { exact: false })
    isBroken = false
    await userEvent.click(button('Try again'))
    expect(await screen.findByText('No MCP templates yet')).toBeInTheDocument()
  })
})

describe('Creating an MCP template', () => {
  it('sends trimmed settings once and opens the new template', async () => {
    let sent: unknown
    const backend = templatesBackend({
      [`POST ${TEMPLATES}`]: ({ body }) => {
        sent = body
        return json(github(), 201)
      },
    })
    const { router } = await renderApp('/admin/mcp-templates', backend)
    await userEvent.click(await screen.findByRole('button', { name: 'Create template' }))

    await userEvent.type(field('Name'), '  GitHub ')
    await userEvent.type(field('Default server URL'), 'https://mcp.example.com')
    await userEvent.selectOptions(screen.getByRole('combobox', { name: 'Authentication' }), 'API_KEY')
    await userEvent.click(button('Add header'))
    await userEvent.type(field('Header name'), 'X-Org')
    await userEvent.type(field('Default value'), 'main')
    await userEvent.click(button('Create'))

    await waitFor(() => expect(router.state.location.pathname).toBe(`/admin/mcp-templates/${GITHUB}`))
    expect(sent).toEqual({
      name: 'GitHub',
      description: null,
      defaultUrl: 'https://mcp.example.com',
      authenticationType: 'API_KEY',
      headers: [{ name: 'X-Org', defaultValue: 'main', isSecret: false }],
    })
    expect(backend.calls('POST', TEMPLATES)).toHaveLength(1)
  })

  it('drops the default value of a header marked secret', async () => {
    let sent: { headers?: unknown } = {}
    await renderApp(
      '/admin/mcp-templates',
      templatesBackend({
        [`POST ${TEMPLATES}`]: ({ body }) => {
          sent = body as typeof sent
          return json(github(), 201)
        },
      }),
    )
    await userEvent.click(await screen.findByRole('button', { name: 'Create template' }))
    await userEvent.type(field('Name'), 'GitHub')
    await userEvent.selectOptions(screen.getByRole('combobox', { name: 'Authentication' }), 'NONE')
    await userEvent.click(button('Add header'))
    await userEvent.type(field('Header name'), 'X-Key')
    await userEvent.type(field('Default value'), 'typed by mistake')
    await userEvent.click(screen.getByRole('checkbox', { name: 'Secret' }))

    expect(screen.queryByRole('textbox', { name: 'Default value' })).not.toBeInTheDocument()
    await userEvent.click(button('Create'))
    await waitFor(() => expect(sent.headers).toEqual([{ name: 'X-Key', defaultValue: null, isSecret: true }]))
  })

  it('asks for the missing fields and rejects repeated header names before sending', async () => {
    const backend = templatesBackend()
    await renderApp('/admin/mcp-templates', backend)
    await userEvent.click(await screen.findByRole('button', { name: 'Create template' }))
    await userEvent.click(button('Add header'))
    await userEvent.click(button('Add header'))
    await userEvent.click(button('Add header'))
    const names = screen.getAllByRole('textbox', { name: 'Header name' })
    await userEvent.type(names[0]!, 'X-Org')
    await userEvent.type(names[1]!, 'x-org')
    await userEvent.click(button('Create'))

    expect(screen.getByText('Enter a name.')).toBeInTheDocument()
    expect(screen.getByText('Choose how projects authenticate.')).toBeInTheDocument()
    expect(names[1]).toHaveAccessibleDescription('Another header already uses this name.')
    expect(names[2]).toHaveAccessibleDescription('Enter a header name, or remove this header.')
    expect(backend.calls('POST', TEMPLATES)).toHaveLength(0)

    await userEvent.click(button('Remove header 2'))
    expect(screen.getAllByRole('textbox', { name: 'Header name' })).toEqual([names[0], names[2]])
  })

  it('keeps what was typed when the backend rejects it', async () => {
    await renderApp(
      '/admin/mcp-templates',
      templatesBackend({
        [`POST ${TEMPLATES}`]: () => apiError(409, 'MCP_TEMPLATE_NAME_ALREADY_EXISTS', 'Another MCP template already uses this name.'),
      }),
    )
    await userEvent.click(await screen.findByRole('button', { name: 'Create template' }))
    await userEvent.type(field('Name'), 'GitHub')
    await userEvent.selectOptions(screen.getByRole('combobox', { name: 'Authentication' }), 'NONE')
    await userEvent.click(button('Create'))

    const failure = await screen.findByRole('alert')
    expect(failure).toHaveTextContent('Another MCP template already uses this name.')
    expect(failure).toHaveTextContent('req-MCP_TEMPLATE_NAME_ALREADY_EXISTS')
    expect(field('Name')).toHaveValue('GitHub')
  })
})

describe('An MCP template', () => {
  it('saves an edit as a new version and keeps the original readable', async () => {
    let current = github()
    let versions = [seeded]
    let sent: unknown
    await openEdit({
      [`GET ${GITHUB_PATH}`]: () => json(current),
      [`GET ${GITHUB_PATH}/versions`]: ({ search }) => page(versions, search),
      [`PUT ${GITHUB_PATH}`]: ({ body }) => {
        sent = body
        current = github(second)
        versions = [second, seeded]
        return json(current)
      },
    })
    expect(field('Default server URL')).toHaveValue(seeded.defaultUrl)
    await userEvent.clear(field('Description'))
    await userEvent.type(field('Description'), 'Repositories only.')
    await userEvent.click(button('Save new version'))

    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
    expect(sent).toMatchObject({ versionNumber: 1, name: 'GitHub', description: 'Repositories only.' })
    const settings = screen.getByRole('region', { name: 'Current settings' })
    expect(settings).toHaveTextContent('Version 2')
    expect(settings).toHaveTextContent('X-MCP-Toolsets default repos')
    expect(settings).toHaveTextContent('X-Team-Key secret, entered by each project')

    await userEvent.click(await screen.findByRole('button', { name: 'Show settings of version 1' }))
    const original = screen.getByRole('region', { name: 'Settings of version 1' })
    expect(original).toHaveTextContent('Hosted GitHub.')
    expect(within(original).queryByRole('textbox')).not.toBeInTheDocument()
    expect(within(original).queryByRole('button')).not.toBeInTheDocument()
    const history = screen.getByRole('table', { name: 'Version history' })
    expect(history).toHaveTextContent('2 (latest)Alice Chen')
    expect(history).toHaveTextContent('1System')
  })

  it('keeps a conflicting draft until the admin loads the latest version', async () => {
    let current = github()
    const sentVersions: unknown[] = []
    await openEdit({
      [`GET ${GITHUB_PATH}`]: () => json(current),
      [`PUT ${GITHUB_PATH}`]: ({ body }) => {
        const { versionNumber } = body as { versionNumber: number }
        sentVersions.push(versionNumber)
        if (versionNumber !== 2) return apiError(409, 'MCP_TEMPLATE_VERSION_CONFLICT', 'Someone else saved a newer version.')
        return json(github({ ...second, versionNumber: 3 }))
      },
    })
    await userEvent.type(field('Description'), ' Mine')
    current = github(second)
    await userEvent.click(button('Save new version'))

    expect(await screen.findByRole('alert')).toHaveTextContent('Someone else saved a newer version.')
    expect(field('Description')).toHaveValue('Hosted GitHub. Mine')

    await userEvent.click(button('Discard my changes and load the latest version'))
    await waitFor(() => expect(field('Description')).toHaveValue('Repositories only.'))
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
    await userEvent.click(button('Save new version'))
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
    expect(sentVersions).toEqual([1, 2])
  })

  it('stays open and sends nothing twice while a save is in flight', async () => {
    const answer = deferred<Response>()
    const { backend } = await openEdit({ [`PUT ${GITHUB_PATH}`]: () => answer.promise })
    await userEvent.click(button('Save new version'))

    expect(button('Save new version')).toBeDisabled()
    await userEvent.keyboard('{Escape}')
    expect(screen.getByRole('dialog')).toBeInTheDocument()

    answer.resolve(json(github(second)))
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
    expect(backend.calls('PUT', GITHUB_PATH)).toHaveLength(1)
  })

  it('disables a template only after confirmation', async () => {
    let sent: unknown
    await renderApp(
      `/admin/mcp-templates/${GITHUB}`,
      templatesBackend({
        [`PATCH ${GITHUB_PATH}/enabled`]: ({ body }) => {
          sent = body
          return json(github(seeded, { enabled: false }))
        },
      }),
    )
    await userEvent.click(await screen.findByRole('button', { name: 'Disable' }))
    expect(sent).toBeUndefined()
    await userEvent.click(within(screen.getByRole('dialog')).getByRole('button', { name: 'Disable' }))

    expect(await screen.findByRole('button', { name: 'Enable' })).toBeInTheDocument()
    expect(sent).toEqual({ enabled: false })
    expect(screen.getByRole('region', { name: 'Current settings' })).toHaveTextContent('Disabled')
  })

  it('returns to the list after deleting a template', async () => {
    let isDeleted = false
    const { router } = await renderApp(
      `/admin/mcp-templates/${GITHUB}`,
      templatesBackend({
        [`GET ${TEMPLATES}`]: ({ search }) => page(isDeleted ? [] : [summaryOf(github())], search),
        [`DELETE ${GITHUB_PATH}`]: () => {
          isDeleted = true
          return new Response(null, { status: 204 })
        },
      }),
    )
    await userEvent.click(await screen.findByRole('button', { name: 'Delete' }))
    await userEvent.click(within(screen.getByRole('dialog')).getByRole('button', { name: 'Delete' }))

    expect(await screen.findByText('No MCP templates yet')).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/admin/mcp-templates')
  })

  it('says the template and its versions are loading until they arrive', async () => {
    const template = deferred<Response>()
    const versions = deferred<Response>()
    await renderApp(
      `/admin/mcp-templates/${GITHUB}`,
      templatesBackend({
        [`GET ${GITHUB_PATH}`]: () => template.promise,
        [`GET ${GITHUB_PATH}/versions`]: () => versions.promise,
      }),
    )

    expect(await screen.findByText('Loading MCP template…')).toBeInTheDocument()
    template.resolve(json(github()))
    expect(await screen.findByText('Loading versions…')).toBeInTheDocument()
    versions.resolve(page([seeded], new URLSearchParams()))
    expect(await screen.findByRole('table', { name: 'Version history' })).toBeInTheDocument()
  })

  it('says when a template does not exist', async () => {
    await renderApp(
      `/admin/mcp-templates/${GITHUB}`,
      templatesBackend({ [`GET ${GITHUB_PATH}`]: () => apiError(404, 'MCP_TEMPLATE_NOT_FOUND', 'MCP template not found.') }),
    )

    expect(await screen.findByRole('alert')).toHaveTextContent('MCP template not found')
    expect(screen.getByRole('link', { name: 'Back to MCP templates' })).toBeInTheDocument()
  })
})
