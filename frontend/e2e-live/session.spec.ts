import { expect, test } from '@playwright/test'
import { inNavigation, press } from '../e2e/viewport'
import { ACCOUNTS, requirePassword, signIn } from './sign-in'

requirePassword()

test('sign in, refresh and sign out against Keycloak', async ({ page }, testInfo) => {
  await page.goto('/')
  await expect(page.getByRole('heading', { name: 'Sign in to Incident Copilot' })).toBeVisible()

  await signIn(page, 'alice')
  await expect(page.getByRole('heading', { name: `Welcome, ${ACCOUNTS.alice.name}` })).toBeVisible()
  await expect(page.getByRole('link', { name: 'Manage users' })).toBeVisible()
  await page.reload()
  await expect(page.getByRole('heading', { name: `Welcome, ${ACCOUNTS.alice.name}` })).toBeVisible()

  await page.getByRole('main').getByRole('link', { name: 'Manage users' }).click()
  await expect(page.getByRole('table', { name: 'Users' })).toBeVisible()
  await page.goto('/')
  await inNavigation(page, testInfo, (navigation) => press(navigation.getByRole('button', { name: 'Sign out' }), testInfo))
  await expect(page).toHaveURL('http://localhost:5173/signed-out.html')

  await page.goto('/')
  await expect(page.getByRole('heading', { name: 'Sign in to Incident Copilot' })).toBeVisible()
})

test('an account without grants sees no access and signs out', async ({ page }) => {
  await signIn(page, 'carol')

  await expect(page.getByText("You don't have access to any projects yet")).toBeVisible()
  await expect(page.getByRole('link', { name: 'Manage users' })).toHaveCount(0)
  await page.goto('/admin/users')
  await expect(page.getByText("You don't have access to this page")).toBeVisible()

  await page.goto('/')
  await page.getByRole('main').getByRole('button', { name: 'Sign out' }).click()
  await expect(page).toHaveURL('http://localhost:5173/signed-out.html')
})

test('a session that ends while a request is in flight shows the expired state and no data', async ({ page }) => {
  await signIn(page, 'alice')
  await expect(page.getByRole('heading', { name: `Welcome, ${ACCOUNTS.alice.name}` })).toBeVisible()

  let releaseUsers!: () => void
  const usersHeld = new Promise<void>((resolve) => (releaseUsers = resolve))
  await page.route('**/api/v1/users?**', async (route) => {
    await usersHeld
    await route.continue()
  })
  await page.getByRole('main').getByRole('link', { name: 'Manage users' }).click()
  await expect(page.getByText('Loading users…')).toBeVisible()

  // End the server session while the list is still on its way. The request then reaches
  // the backend without a session and gets a real 401.
  const { token } = (await (await page.request.get('/api/v1/csrf')).json()) as { token: string }
  await page.request.post('/logout', { form: { _csrf: token }, maxRedirects: 0 })
  releaseUsers()

  await expect(page.getByRole('heading', { name: 'Your session has expired' })).toBeVisible()
  await expect(page.getByRole('table', { name: 'Users' })).toHaveCount(0)
  await page.reload()
  await expect(page.getByRole('heading', { name: 'Sign in to Incident Copilot' })).toBeVisible()
})
