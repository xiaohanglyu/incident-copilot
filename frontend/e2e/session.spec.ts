import { expect, test } from '@playwright/test'
import { MockBackend, user } from './mock-backend'
import { inNavigation, press } from './viewport'

const alice = user('Alice Chen', { globalRoles: ['ADMIN'] })
const carol = user('Carol Diaz')

test('the session survives a refresh and the account stays visible', async ({ page }, testInfo) => {
  const backend = new MockBackend().addUser(alice)
  backend.signIn(alice)
  await backend.install(page)

  await page.goto('/')
  await expect(page.getByRole('heading', { name: 'Welcome, Alice Chen' })).toBeVisible()
  await page.reload()
  await expect(page.getByRole('heading', { name: 'Welcome, Alice Chen' })).toBeVisible()
  await expect(page.getByTestId('own-user-id')).toHaveText(alice.id)
  await inNavigation(page, testInfo, async (navigation) => {
    await expect(navigation.getByTestId('account-name')).toHaveText('Alice Chen')
  })
})

test('without a session the app offers sign-in, which starts the backend flow', async ({ page }) => {
  await new MockBackend().install(page)

  await page.goto('/')

  await expect(page.getByRole('heading', { name: 'Sign in to Incident Copilot' })).toBeVisible()
  await expect(page.getByRole('link', { name: 'Sign in' })).toHaveAttribute('href', '/oauth2/authorization/keycloak')
})

test('the sign-in error and signed-out pages open without a session', async ({ page }) => {
  const backend = new MockBackend()
  await backend.install(page)
  const signInRequests: string[] = []
  page.on('request', (request) => {
    if (new URL(request.url()).pathname.startsWith('/oauth2/')) signInRequests.push(request.url())
  })

  for (const [path, heading, linkLabel] of [
    ['/sign-in-error', 'Sign-in did not complete', 'Try signing in again'],
    ['/signed-out', 'You are signed out', 'Sign in again'],
  ] as const) {
    await page.goto(path)
    await expect(page.getByRole('heading', { name: heading })).toBeVisible()
    await page.reload()
    await expect(page.getByRole('heading', { name: heading })).toBeVisible()
    await expect(page.getByRole('link', { name: linkLabel })).toHaveAttribute('href', '/oauth2/authorization/keycloak')
    await expect(page.getByRole('heading', { name: 'Sign in to Incident Copilot' })).toHaveCount(0)
    await expect(page).toHaveURL(path)
  }
  expect(signInRequests).toEqual([])
  expect(backend.logoutTokens).toEqual([])
})

test('an account without grants sees no access and can sign out', async ({ page }, testInfo) => {
  const backend = new MockBackend().addUser(carol)
  backend.signIn(carol)
  await backend.install(page)

  await page.goto('/')
  await expect(page.getByText("You don't have access to any projects yet")).toBeVisible()
  await press(page.getByRole('main').getByRole('button', { name: 'Sign out' }), testInfo)

  await expect(page).toHaveURL('/signed-out')
  await expect(page.getByRole('heading', { name: 'You are signed out' })).toBeVisible()
  expect(backend.logoutTokens).toEqual(['mock-csrf-token'])
})

test('a session that expires while a request is in flight shows no stale data', async ({ page }) => {
  const backend = new MockBackend().addUser(alice, carol)
  backend.signIn(alice)
  await backend.install(page)
  const release = backend.hold('GET /api/v1/users')

  await page.goto('/admin/users')
  await expect(page.getByText('Loading users…')).toBeVisible()
  backend.currentUserId = null
  release()

  await expect(page.getByRole('heading', { name: 'Your session has expired' })).toBeVisible()
  await expect(page.getByRole('table', { name: 'Users' })).toHaveCount(0)
  await expect(page.getByText('Carol Diaz')).toHaveCount(0)
  await page.reload()
  await expect(page.getByRole('heading', { name: 'Sign in to Incident Copilot' })).toBeVisible()
})
