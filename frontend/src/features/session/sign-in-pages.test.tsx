import { screen } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { renderApp } from '@/test/render-app'
import { testBackend } from '@/test/test-backend'

const signedOutBackend = () => testBackend({ user: null })

describe('sign-in error page', () => {
  it('explains the failed sign-in and offers a retry without a session', async () => {
    await renderApp('/sign-in-error', signedOutBackend())

    expect(await screen.findByRole('heading', { name: 'Sign-in did not complete' })).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Try signing in again' })).toHaveAttribute('href', '/oauth2/authorization/keycloak')
    expect(screen.queryByRole('heading', { name: 'Sign in to Incident Copilot' })).not.toBeInTheDocument()
    expect(document.title).toBe('Sign-in failed · Incident Copilot')
  })

  it('shows no provider error details passed in the address', async () => {
    await renderApp('/sign-in-error?error=access_denied&error_description=User%20cancelled%20login', signedOutBackend())

    expect(await screen.findByRole('heading', { name: 'Sign-in did not complete' })).toBeInTheDocument()
    expect(document.body).not.toHaveTextContent(/access_denied|User cancelled login/)
  })
})

describe('signed-out page', () => {
  it('confirms the sign-out and offers to sign in again without a session', async () => {
    await renderApp('/signed-out', signedOutBackend())

    expect(await screen.findByRole('heading', { name: 'You are signed out' })).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Sign in again' })).toHaveAttribute('href', '/oauth2/authorization/keycloak')
    expect(screen.queryByRole('heading', { name: 'Sign in to Incident Copilot' })).not.toBeInTheDocument()
    expect(document.title).toBe('Signed out · Incident Copilot')
  })

  it('does not sign out a signed-in user who opens it directly', async () => {
    const { submitLogout, session } = await renderApp('/signed-out')

    expect(await screen.findByRole('heading', { name: 'You are signed out' })).toBeInTheDocument()
    expect(submitLogout).not.toHaveBeenCalled()
    expect(session.getState().status).toBe('authenticated')
  })
})

describe('sign-in links with another registration ID', () => {
  afterEach(() => {
    vi.unstubAllEnvs()
    vi.resetModules()
  })

  it.each([
    ['/sign-in-error', 'Try signing in again'],
    ['/signed-out', 'Sign in again'],
  ])('%s links to the enterprise sign-in', async (path, linkLabel) => {
    vi.stubEnv('VITE_OIDC_REGISTRATION_ID', 'enterprise')
    vi.resetModules()
    const { renderApp: renderAppWithEnterprise } = await import('@/test/render-app')
    const { testBackend: enterpriseBackend } = await import('@/test/test-backend')

    await renderAppWithEnterprise(path, enterpriseBackend({ user: null }))

    expect(await screen.findByRole('link', { name: linkLabel })).toHaveAttribute('href', '/oauth2/authorization/enterprise')
  })
})
