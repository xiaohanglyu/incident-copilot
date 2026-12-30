import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import { captureLogs } from '@/test/capture-logs'
import { renderApp } from '@/test/render-app'
import { alice, apiError, json, ownerOf, page, testBackend, type TestRequest } from '@/test/test-backend'
import type { Member } from './member-api'

const PROJECT = 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa'
const BOB = '22222222-2222-4222-8222-222222222222'
const project = { id: PROJECT, name: 'Commerce', description: null, status: 'ACTIVE', createdBy: alice.id, createdAt: '2026-01-01T00:00:00Z', updatedAt: '2026-01-01T00:00:00Z' }

function membersBackend(members: Member[], add: (request: TestRequest) => Response) {
  return testBackend({
    grants: ownerOf(PROJECT),
    handlers: {
      'GET /api/v1/projects': ({ search }) => page([project], search),
      [`GET /api/v1/projects/${PROJECT}/members`]: ({ search }) => page(members, search),
      [`POST /api/v1/projects/${PROJECT}/members`]: add,
    },
  })
}

const self: Member = { userId: alice.id, displayName: 'Alice Chen', email: 'alice@example.com', status: 'ACTIVE', roles: ['PROJECT_OWNER'] }
const bob: Member = { userId: BOB, displayName: 'Bob Li', email: 'bob@example.com', status: 'ACTIVE', roles: ['STAKEHOLDER'] }

async function chooseRole(name: string) {
  await userEvent.click(screen.getByRole('checkbox', { name: new RegExp(`^${name}`) }))
}

describe('Members page', () => {
  it('lets nobody change their own roles from the list', async () => {
    await renderApp(`/projects/${PROJECT}/members`, membersBackend([self, bob], () => json({})))

    const table = await screen.findByRole('table', { name: 'Members' })
    const ownRow = within(table).getByText('Alice Chen').closest('tr')!
    expect(within(ownRow).queryByRole('button')).not.toBeInTheDocument()
    expect(within(table).getByRole('button', { name: 'Edit roles of Bob Li' })).toBeInTheDocument()
  })

  it('explains form errors next to their fields without sending anything', async () => {
    const backend = membersBackend([self], () => json({}))
    await renderApp(`/projects/${PROJECT}/members`, backend)
    await screen.findByRole('table', { name: 'Members' })

    await userEvent.click(screen.getByRole('button', { name: 'Add member' }))
    expect(screen.getByLabelText('Email or user ID')).toHaveAccessibleDescription(/Enter an email address or a user ID/)
    expect(screen.getByText('Choose at least one role.')).toBeInTheDocument()

    await userEvent.type(screen.getByLabelText('Email or user ID'), 'not an email')
    await userEvent.click(screen.getByRole('button', { name: 'Add member' }))
    expect(screen.getByLabelText('Email or user ID')).toHaveAccessibleDescription(/complete email address/)
    expect(backend.calls('POST', `/api/v1/projects/${PROJECT}/members`)).toHaveLength(0)
  })

  it('keeps the roles and asks for a user ID when an email is ambiguous, then adds by ID', async () => {
    const members = [self]
    const bodies: unknown[] = []
    const backend = membersBackend(members, ({ body }) => {
      bodies.push(body)
      if ('email' in (body as object)) return apiError(409, 'AMBIGUOUS_EMAIL')
      const added: Member = { ...bob, roles: ['ON_CALL_ENGINEER'] }
      members.push(added)
      return json(added, 201)
    })
    await renderApp(`/projects/${PROJECT}/members`, backend)
    await screen.findByRole('table', { name: 'Members' })
    const field = screen.getByLabelText('Email or user ID')

    await userEvent.type(field, '  Shared@Example.com ')
    await chooseRole('On-call engineer')
    await userEvent.click(screen.getByRole('button', { name: 'Add member' }))

    await waitFor(() => expect(field).toHaveAccessibleDescription(/enter it instead/))
    expect(screen.getByRole('checkbox', { name: /^On-call engineer/ })).toBeChecked()

    await userEvent.clear(field)
    await userEvent.type(field, BOB.toUpperCase())
    await userEvent.click(screen.getByRole('button', { name: 'Add member' }))

    expect(await screen.findByText('Bob Li')).toBeInTheDocument()
    expect(bodies).toEqual([
      { email: 'Shared@Example.com', roles: ['ON_CALL_ENGINEER'] },
      { userId: BOB, roles: ['ON_CALL_ENGINEER'] },
    ])
  })

  it('offers role editing separately for someone who is already a member', async () => {
    const backend = membersBackend([self, bob], () => apiError(409, 'ALREADY_PROJECT_MEMBER'))
    await renderApp(`/projects/${PROJECT}/members`, backend)
    await screen.findByRole('table', { name: 'Members' })

    await userEvent.type(screen.getByLabelText('Email or user ID'), 'BOB@example.com')
    await chooseRole('Owner')
    await userEvent.click(screen.getByRole('button', { name: 'Add member' }))
    expect(await screen.findByText(/already a member/)).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Edit their roles' }))

    const dialog = await screen.findByRole('dialog', { name: 'Edit roles' })
    expect(within(dialog).getByRole('checkbox', { name: /^Stakeholder/ })).toBeChecked()
    expect(within(dialog).getByRole('checkbox', { name: /^Owner/ })).not.toBeChecked()
  })

  it.each([
    ['USER_NOT_FOUND', /No account matches/],
    ['USER_DISABLED', /account is disabled/],
    ['SELF_MODIFICATION_NOT_ALLOWED', /cannot change your own/],
  ])('explains %s by the identifier field', async (code, message) => {
    const backend = membersBackend([self], () => apiError(code === 'USER_NOT_FOUND' ? 404 : 409, code))
    await renderApp(`/projects/${PROJECT}/members`, backend)
    await screen.findByRole('table', { name: 'Members' })

    await userEvent.type(screen.getByLabelText('Email or user ID'), 'someone@example.com')
    await chooseRole('Stakeholder')
    await userEvent.click(screen.getByRole('button', { name: 'Add member' }))

    await waitFor(() => expect(screen.getByLabelText('Email or user ID')).toHaveAccessibleDescription(message))
    expect(backend.calls('POST', `/api/v1/projects/${PROJECT}/members`)).toHaveLength(1)
  })

  it('explains a last-owner conflict when roles change', async () => {
    const backend = membersBackend([self, bob], () => json({}))
    const original = backend.mock.getMockImplementation()!
    backend.mock.mockImplementation(async (input, init) =>
      init?.method === 'PUT' ? apiError(409, 'LAST_ACTIVE_PROJECT_OWNER') : original(input, init),
    )
    await renderApp(`/projects/${PROJECT}/members`, backend)

    await userEvent.click(await screen.findByRole('button', { name: 'Edit roles of Bob Li' }))
    const dialog = await screen.findByRole('dialog', { name: 'Edit roles' })
    await userEvent.click(within(dialog).getByRole('button', { name: 'Save roles' }))

    expect(await within(dialog).findByRole('alert')).toHaveTextContent('at least one active owner')
  })

  it('logs adding, changing and removing a member without personal details', async () => {
    const logs = captureLogs()
    const backend = testBackend({
      grants: ownerOf(PROJECT),
      handlers: {
        'GET /api/v1/projects': ({ search }) => page([project], search),
        [`GET /api/v1/projects/${PROJECT}/members`]: ({ search }) => page([self, bob], search),
        [`POST /api/v1/projects/${PROJECT}/members`]: () => json(bob, 201),
        [`PUT /api/v1/projects/${PROJECT}/members/${BOB}/roles`]: () => new Response(null, { status: 204 }),
        [`DELETE /api/v1/projects/${PROJECT}/members/${BOB}`]: () => new Response(null, { status: 204 }),
      },
    })
    await renderApp(`/projects/${PROJECT}/members`, backend)
    await screen.findByRole('table', { name: 'Members' })

    await userEvent.type(screen.getByLabelText('Email or user ID'), 'bob@example.com')
    await chooseRole('Stakeholder')
    await userEvent.click(screen.getByRole('button', { name: 'Add member' }))
    await waitFor(() => expect(screen.getByLabelText('Email or user ID')).toHaveValue(''))

    await userEvent.click(screen.getByRole('button', { name: 'Edit roles of Bob Li' }))
    await userEvent.click(within(screen.getByRole('dialog')).getByRole('button', { name: 'Save roles' }))
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())

    await userEvent.click(screen.getByRole('button', { name: 'Remove Bob Li' }))
    await userEvent.click(within(screen.getByRole('dialog')).getByRole('button', { name: 'Remove' }))
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())

    expect(logs.find('user.action', { action: 'add-member', projectId: PROJECT })).toHaveLength(1)
    expect(logs.find('user.action', { action: 'change-member-roles', projectId: PROJECT, userId: BOB })).toHaveLength(1)
    expect(logs.find('user.action', { action: 'remove-member', projectId: PROJECT, userId: BOB })).toHaveLength(1)
    for (const personal of ['Bob Li', 'bob@example.com']) expect(logs.text()).not.toContain(personal)
  })

  it('hides the members on a 403 and keeps the session', async () => {
    const backend = testBackend({
      grants: ownerOf(PROJECT),
      handlers: {
        'GET /api/v1/projects': ({ search }) => page([project], search),
        [`GET /api/v1/projects/${PROJECT}/members`]: () => apiError(403, 'FORBIDDEN'),
      },
    })
    const { session } = await renderApp(`/projects/${PROJECT}/members`, backend)

    expect(await screen.findByText("You don't have access to this page")).toBeInTheDocument()
    expect(screen.queryByRole('table', { name: 'Members' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Add member' })).not.toBeInTheDocument()
    expect(session.getState().status).toBe('authenticated')
  })
})
