import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import { captureLogs } from '@/test/capture-logs'
import { renderApp } from '@/test/render-app'
import { adminGrants, json, page, testBackend } from '@/test/test-backend'
import type { UserDetail } from './user-api'

const BOB = '22222222-2222-4222-8222-222222222222'
const bob: UserDetail = {
  id: BOB,
  displayName: 'Bob Li',
  email: 'bob@example.com',
  status: 'ACTIVE',
  globalRoles: [],
  lastLoginAt: null,
  createdAt: '2026-01-01T00:00:00Z',
  updatedAt: '2026-01-01T00:00:00Z',
  disabledAt: null,
  disabledBy: null,
}

describe('User administration logging', () => {
  it('logs role and status changes without personal details', async () => {
    const logs = captureLogs()
    const backend = testBackend({
      grants: adminGrants,
      handlers: {
        'GET /api/v1/projects': ({ search }) => page([], search),
        [`GET /api/v1/users/${BOB}`]: () => json(bob),
        [`PUT /api/v1/users/${BOB}/roles`]: () => new Response(null, { status: 204 }),
        [`PATCH /api/v1/users/${BOB}/status`]: () => new Response(null, { status: 204 }),
      },
    })
    await renderApp(`/admin/users/${BOB}`, backend)

    await userEvent.click(await screen.findByRole('checkbox', { name: /^Admin/ }))
    await userEvent.click(screen.getByRole('button', { name: 'Save roles' }))
    await waitFor(() => expect(backend.calls('PUT', `/api/v1/users/${BOB}/roles`)).toHaveLength(1))

    await userEvent.click(screen.getByRole('button', { name: 'Disable account' }))
    await userEvent.click(within(screen.getByRole('dialog')).getByRole('button', { name: 'Disable' }))
    await waitFor(() => expect(backend.calls('PATCH', `/api/v1/users/${BOB}/status`)).toHaveLength(1))

    expect(logs.find('user.action', { action: 'change-global-roles', userId: BOB })).toHaveLength(1)
    expect(logs.find('user.action', { action: 'change-user-status', userId: BOB, toStatus: 'DISABLED' })).toHaveLength(1)
    expect(logs.text()).not.toContain('Bob Li')
    expect(logs.text()).not.toContain('bob@example.com')
  })
})
