import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import { captureLogs } from '@/test/capture-logs'
import { renderApp } from '@/test/render-app'
import { adminGrants, json, page, testBackend } from '@/test/test-backend'

const PROJECT = 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa'
const BOB = '22222222-2222-4222-8222-222222222222'
const projectNamed = (name: string) => ({
  id: PROJECT,
  name,
  description: null,
  status: 'ACTIVE',
  createdAt: '2026-01-01T00:00:00Z',
  updatedAt: '2026-01-01T00:00:00Z',
})
const bob = {
  id: BOB,
  displayName: 'Bob Li',
  email: 'bob@example.com',
  status: 'ACTIVE',
  globalRoles: [],
  lastLoginAt: null,
  createdAt: '2026-01-01T00:00:00Z',
}

function projectsBackend() {
  let current = projectNamed('Commerce')
  return testBackend({
    grants: adminGrants,
    handlers: {
      'GET /api/v1/projects': ({ search }) => page([current], search),
      'POST /api/v1/projects': () => json(current, 201),
      'GET /api/v1/users': ({ search }) => page([bob], search),
      [`PATCH /api/v1/projects/${PROJECT}`]: ({ body }) => {
        current = projectNamed((body as { name: string }).name)
        return json(current)
      },
      [`PATCH /api/v1/projects/${PROJECT}/status`]: () => new Response(null, { status: 204 }),
    },
  })
}

describe('Project administration', () => {
  it('shows a new name in the admin list after an edit, and logs the edit without the name', async () => {
    const logs = captureLogs()
    await renderApp('/admin/projects', projectsBackend())
    const table = await screen.findByRole('table', { name: 'Projects' })

    await userEvent.click(within(table).getByRole('button', { name: 'Edit' }))
    const name = within(screen.getByRole('dialog')).getByLabelText('Project name')
    await userEvent.clear(name)
    await userEvent.type(name, 'Payments')
    await userEvent.click(within(screen.getByRole('dialog')).getByRole('button', { name: 'Save' }))

    expect(await within(table).findByRole('link', { name: 'Payments' })).toBeInTheDocument()
    expect(logs.find('user.action', { action: 'edit-project', projectId: PROJECT })).toHaveLength(1)
    expect(logs.text()).not.toContain('Payments')
  })

  it('logs a status change with the project and its new status', async () => {
    const logs = captureLogs()
    const backend = projectsBackend()
    await renderApp('/admin/projects', backend)

    await userEvent.click(await screen.findByRole('button', { name: 'Disable Commerce' }))
    await userEvent.click(within(screen.getByRole('dialog')).getByRole('button', { name: 'Disable' }))

    await waitFor(() => expect(backend.calls('PATCH', `/api/v1/projects/${PROJECT}/status`)).toHaveLength(1))
    expect(logs.find('user.action', { action: 'change-project-status', projectId: PROJECT, toStatus: 'DISABLED' })).toHaveLength(1)
  })

  it('logs a creation only once the form is valid', async () => {
    const logs = captureLogs()
    const backend = projectsBackend()
    await renderApp('/admin/projects', backend)

    await userEvent.click(await screen.findByRole('button', { name: 'Create project' }))
    const dialog = screen.getByRole('dialog')
    await userEvent.type(within(dialog).getByLabelText('Project name'), 'Secret launch')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Create' }))
    expect(within(dialog).getByText('Choose at least one active owner.')).toBeInTheDocument()
    expect(logs.find('user.action', { action: 'create-project' })).toHaveLength(0)

    await userEvent.type(within(dialog).getByLabelText('Find an owner by email or user ID'), BOB)
    await userEvent.click(within(dialog).getByRole('button', { name: 'Find' }))
    await userEvent.click(await within(dialog).findByRole('button', { name: 'Add as owner' }))
    await userEvent.click(within(dialog).getByRole('button', { name: 'Create' }))

    await waitFor(() => expect(backend.calls('POST', '/api/v1/projects')).toHaveLength(1))
    expect(logs.find('user.action', { action: 'create-project' })).toHaveLength(1)
    expect(logs.text()).not.toContain('Secret launch')
  })
})
