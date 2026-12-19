import { expect, test } from '@playwright/test'
import { TEST_BACKEND_APP } from '../playwright.config'

test('with the backend stopped, Home offers a retry instead of redirecting', async ({ page, context }) => {
  await context.clearCookies()
  const pageLoads: string[] = []
  page.on('framenavigated', (frame) => {
    if (frame === page.mainFrame()) pageLoads.push(new URL(frame.url()).pathname)
  })

  await page.goto('/')
  await expect(page.getByText("We couldn't check your session")).toBeVisible()
  await page.reload()
  await expect(page.getByText("We couldn't check your session")).toBeVisible()
  await expect(page.getByRole('button', { name: 'Try again' })).toBeVisible()

  expect(pageLoads.every((path) => path === '/')).toBe(true)
})

test('an unknown URL shows a working home link and history restores each view', async ({ page }) => {
  await page.goto('/')
  await page.goto('/no/such/page')
  await expect(page.getByRole('heading', { name: "We couldn't find that page" })).toBeVisible()
  await page.reload()
  await expect(page.getByRole('heading', { name: "We couldn't find that page" })).toBeVisible()

  await page.getByRole('link', { name: 'Go to Home' }).click()
  await expect(page).toHaveURL('/')
  await expect(page.getByRole('heading', { level: 1, name: 'Home' })).toBeVisible()

  await page.goBack()
  await expect(page).toHaveURL('/no/such/page')
  await expect(page.getByRole('heading', { name: "We couldn't find that page" })).toBeVisible()

  await page.goForward()
  await expect(page).toHaveURL('/')
  await expect(page.getByRole('heading', { level: 1, name: 'Home' })).toBeVisible()
})

test.describe('behind the Vite proxy', () => {
  test.use({ baseURL: TEST_BACKEND_APP })

  test('an API response reaches the browser unchanged, not the SPA page', async ({ page }) => {
    const response = await page.goto('/api/v1/me')

    expect(response!.status()).toBe(401)
    expect(response!.headers()['x-test-backend']).toBe('yes')
    expect(response!.headers()['x-request-id']).toBe('test-backend-request')
    expect(await response!.json()).toEqual({
      code: 'UNAUTHENTICATED',
      message: 'Sign in first.',
      requestId: 'test-backend-request',
    })
  })

  test('a same-origin fetch from the app reaches the backend', async ({ page }) => {
    await page.goto('/')

    const result = await page.evaluate(async () => {
      const response = await fetch('/api/v1/me', { headers: { Accept: 'application/json' } })
      return { status: response.status, body: await response.json() }
    })

    expect(result).toEqual({
      status: 401,
      body: { code: 'UNAUTHENTICATED', message: 'Sign in first.', requestId: 'test-backend-request' },
    })
  })

  test('sign-in redirects bypass the SPA fallback and the sign-in pages stay in React', async ({ page }) => {
    const redirect = await page.request.get('/oauth2/authorization/keycloak', {
      headers: { Accept: 'text/html' },
      maxRedirects: 0,
    })
    expect(redirect.status()).toBe(302)
    expect(redirect.headers()['location']).toBe('http://identity-provider.invalid/auth')

    for (const [path, heading] of [
      ['/sign-in-error', 'Sign-in did not complete'],
      ['/signed-out', 'You are signed out'],
    ] as const) {
      const response = await page.goto(path)
      expect(response?.headers()['x-test-backend']).toBeUndefined()
      await expect(page.getByRole('heading', { name: heading })).toBeVisible()
    }
  })
})
