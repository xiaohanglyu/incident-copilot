import { ACCOUNTS, expect, inNavigation, signIn, test } from './fixtures'

test('sign in, refresh and sign out against Keycloak', async ({ page }, testInfo) => {
  await page.goto('/')
  await expect(page.getByRole('heading', { name: 'Sign in to Incident Copilot' })).toBeVisible()

  await signIn(page, 'alice')
  await expect(page.getByRole('link', { name: 'Manage users' })).toBeVisible()
  await page.reload()
  await expect(page.getByRole('heading', { name: 'Welcome, Alice Chen' })).toBeVisible()

  await page.getByRole('main').getByRole('link', { name: 'Manage users' }).click()
  await expect(page.getByRole('table', { name: 'Users' })).toBeVisible()
  await page.goto('/')
  const previousSession = (await page.context().cookies()).find((cookie) => cookie.name === 'SESSION')
  expect(previousSession).toBeDefined()
  await inNavigation(page, testInfo, (navigation) => navigation.getByRole('button', { name: 'Sign out' }).click())
  await expect(page).toHaveURL('http://localhost:5173/signed-out')
  await expect(page.getByRole('heading', { name: 'You are signed out' })).toBeVisible()
  await page.reload()
  await expect(page.getByRole('heading', { name: 'You are signed out' })).toBeVisible()
  await expect(page.getByRole('link', { name: 'Sign in again' })).toHaveAttribute('href', '/oauth2/authorization/keycloak')
  // Presenting the old cookie again proves the server ended the session, not just the browser.
  const withPreviousSession = await page.request.get('/api/v1/me', { headers: { Cookie: `SESSION=${previousSession!.value}` } })
  expect(withPreviousSession.status()).toBe(401)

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
  await expect(page).toHaveURL('http://localhost:5173/signed-out')
})

test('a cancelled sign-in lands on the error page and can start again', async ({ page }) => {
  await page.goto('/')
  await page.getByRole('link', { name: 'Sign in' }).click()
  await expect(page).toHaveURL(/\/realms\/incident-copilot\//)
  const state = new URL(page.url()).searchParams.get('state')

  // What Keycloak sends back when the user cancels, such as from an identity-provider page.
  await page.goto(`/login/oauth2/code/keycloak?error=access_denied&error_description=${encodeURIComponent('User cancelled login')}&state=${state}`)

  await expect(page).toHaveURL('http://localhost:5173/sign-in-error')
  await expect(page.getByRole('heading', { name: 'Sign-in did not complete' })).toBeVisible()
  await expect(page.getByText(/access_denied|User cancelled login/)).toHaveCount(0)
  expect((await page.request.get('/api/v1/me')).status()).toBe(401)

  await page.getByRole('link', { name: 'Try signing in again' }).click()
  await expect(page).toHaveURL(/\/realms\/incident-copilot\//)
  await page.locator('#username').fill(ACCOUNTS.alice.username)
  await page.locator('#password').fill(process.env.KEYCLOAK_TEST_USER_PASSWORD ?? '')
  await page.locator('#kc-login').click()
  await expect(page).toHaveURL('http://localhost:5173/')
  await expect(page.getByRole('heading', { name: `Welcome, ${ACCOUNTS.alice.name}` })).toBeVisible()
})

test('a session that ends while a request is in flight shows the expired state and no data', async ({ page }) => {
  await signIn(page, 'alice')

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
