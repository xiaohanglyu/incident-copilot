import { screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import { renderApp } from '@/test/render-app'
import { adminGrants, alice, apiError, json, page, testBackend } from '@/test/test-backend'

describe('Home', () => {
  it('shows a user without grants a no-access message and a way to sign out', async () => {
    const { submitLogout } = await renderApp('/')

    expect(await screen.findByText("You don't have access to any projects yet")).toBeInTheDocument()
    expect(screen.queryByRole('navigation', { name: 'Administration' })).not.toBeInTheDocument()
    await userEvent.click(screen.getAllByRole('button', { name: 'Sign out' })[0]!)

    expect(submitLogout).toHaveBeenCalledOnce()
  })

  it('hides protected links when grants fail to load, and shows them after a retry', async () => {
    let isFailing = true
    const backend = testBackend({
      grants: adminGrants,
      handlers: {
        'GET /api/v1/me/permissions': ({ search }) =>
          isFailing ? apiError(503, 'SERVICE_UNAVAILABLE', 'Access checks are unavailable.') : page(adminGrants.permissions, search),
        'GET /api/v1/projects': ({ search }) => page([], search),
      },
    })
    await renderApp('/', backend)

    expect(await screen.findByText("We couldn't load your access")).toBeInTheDocument()
    expect(screen.queryByText("You don't have access to any projects yet")).not.toBeInTheDocument()
    expect(screen.queryByRole('link', { name: 'Manage users' })).not.toBeInTheDocument()
    expect(screen.queryByRole('navigation', { name: 'Administration' })).not.toBeInTheDocument()

    isFailing = false
    await userEvent.click(screen.getByRole('button', { name: 'Try again' }))

    expect(await screen.findByRole('link', { name: 'Manage users' })).toBeInTheDocument()
    expect(screen.getByRole('navigation', { name: 'Administration' })).toBeInTheDocument()
  })

  it('shows the email, then the user ID, when the profile has no name', async () => {
    await renderApp('/', testBackend({ user: { ...alice, displayName: null } }))

    expect(await screen.findByRole('heading', { name: 'Welcome, alice@example.com' })).toBeInTheDocument()
    expect(screen.getByTestId('own-user-id')).toHaveTextContent(alice.id)
    expect(screen.getAllByRole('button', { name: 'Copy your user ID' }).length).toBeGreaterThan(0)
  })

  it('shows the signed-out state with a sign-in link on first load without a session', async () => {
    await renderApp('/', testBackend({ user: null }))

    expect(await screen.findByRole('heading', { name: 'Sign in to Incident Copilot' })).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Sign in' })).toHaveAttribute('href', '/oauth2/authorization/keycloak')
  })

  it('shows a recoverable error when the session cannot be checked', async () => {
    let isDown = true
    const backend = testBackend({
      handlers: { 'GET /api/v1/me': () => (isDown ? apiError(502, 'BAD_GATEWAY', 'Bad gateway') : json(alice)) },
    })
    await renderApp('/', backend)

    expect(await screen.findByText("We couldn't check your session")).toBeInTheDocument()
    isDown = false
    await userEvent.click(screen.getByRole('button', { name: 'Try again' }))

    expect(await screen.findByRole('heading', { name: 'Welcome, Alice Chen' })).toBeInTheDocument()
  })
})
