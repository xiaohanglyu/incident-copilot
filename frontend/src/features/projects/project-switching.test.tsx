import { act, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import { renderApp } from '@/test/render-app'
import { alice, deferred, json, page, testBackend } from '@/test/test-backend'

const OWNED = 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa'
const VIEWED = 'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb'
const project = (id: string, name: string) => ({
  id,
  name,
  description: `${name} description`,
  status: 'ACTIVE',
  createdBy: alice.id,
  createdAt: '2026-01-01T00:00:00Z',
  updatedAt: '2026-01-01T00:00:00Z',
})

// Owner of one project, stakeholder of another.
const grants = {
  roles: [
    { role: 'PROJECT_OWNER', projectId: OWNED },
    { role: 'STAKEHOLDER', projectId: VIEWED },
  ],
  permissions: [
    ...['VIEW_PROJECT', 'MANAGE_PROJECT_METADATA', 'MANAGE_PROJECT_MEMBERS'].map((permission) => ({ permission, scope: 'PROJECT', projectId: OWNED })),
    { permission: 'VIEW_PROJECT', scope: 'PROJECT', projectId: VIEWED },
  ],
}

function switchingBackend(ownedMembers: () => Promise<Response> | Response) {
  return testBackend({
    grants,
    handlers: {
      'GET /api/v1/projects': ({ search }) => page([project(OWNED, 'Commerce'), project(VIEWED, 'Billing')], search),
      [`GET /api/v1/projects/${OWNED}`]: () => json(project(OWNED, 'Commerce')),
      [`GET /api/v1/projects/${VIEWED}`]: () => json(project(VIEWED, 'Billing')),
      [`GET /api/v1/projects/${OWNED}/members`]: ownedMembers,
    },
  })
}

describe('switching projects', () => {
  it('removes management controls and the previous project’s data', async () => {
    const { router, queryClient } = await renderApp(
      `/projects/${OWNED}`,
      switchingBackend(() => page([], new URLSearchParams())),
    )
    expect(await screen.findByRole('heading', { name: 'Commerce' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Edit details' })).toBeInTheDocument()
    expect(within(screen.getByRole('navigation', { name: 'Project' })).getByRole('link', { name: 'Members' })).toBeInTheDocument()

    await userEvent.selectOptions(screen.getByLabelText('Current project'), VIEWED)

    expect(router.state.location.pathname).toBe(`/projects/${VIEWED}`)
    expect(await screen.findByRole('heading', { name: 'Billing' })).toBeInTheDocument()
    expect(screen.queryByText('Commerce description')).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Edit details' })).not.toBeInTheDocument()
    expect(within(screen.getByRole('navigation', { name: 'Project' })).queryByRole('link', { name: 'Members' })).not.toBeInTheDocument()
    expect(queryClient.getQueryCache().findAll({ queryKey: ['user', alice.id, 'project', OWNED] })).toHaveLength(0)
  })

  it('ignores a late response from the previous project', async () => {
    const slow = deferred<Response>()
    const { router, queryClient } = await renderApp(`/projects/${OWNED}/members`, switchingBackend(() => slow.promise))
    expect(await screen.findByText('Loading members…')).toBeInTheDocument()

    await act(() => router.navigate(`/projects/${VIEWED}`))
    expect(await screen.findByRole('heading', { name: 'Billing' })).toBeInTheDocument()
    slow.resolve(page([{ userId: 'x', displayName: 'Late member', email: null, status: 'ACTIVE', roles: ['STAKEHOLDER'] }], new URLSearchParams()))

    await waitFor(() => expect(queryClient.getQueryCache().findAll({ queryKey: ['user', alice.id, 'project', OWNED] })).toHaveLength(0))
    expect(screen.queryByText('Late member')).not.toBeInTheDocument()
  })

  it('denies direct access to members of a project the user only views, without asking for them', async () => {
    const backend = switchingBackend(() => page([], new URLSearchParams()))
    await renderApp(`/projects/${VIEWED}/members`, backend)

    expect(await screen.findByText("You don't have access to this page")).toBeInTheDocument()
    expect(backend.calls('GET', `/api/v1/projects/${VIEWED}/members`)).toHaveLength(0)
  })

  it('denies a project the user has no grant in', async () => {
    const backend = switchingBackend(() => page([], new URLSearchParams()))
    await renderApp('/projects/cccccccc-cccc-4ccc-8ccc-cccccccccccc', backend)

    expect(await screen.findByText("You don't have access to this page")).toBeInTheDocument()
  })

  it('keeps an owner out of the admin screens', async () => {
    await renderApp('/admin/users', switchingBackend(() => page([], new URLSearchParams())))

    expect(await screen.findByText("You don't have access to this page")).toBeInTheDocument()
    expect(screen.queryByRole('navigation', { name: 'Administration' })).not.toBeInTheDocument()
  })
})
