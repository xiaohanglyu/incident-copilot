import { expect, test } from '@playwright/test'
import { TEST_BACKEND_APP } from '../playwright.config'

const backendPath = /^\/(api|oauth2|login\/oauth2|logout)(\/|$)|^\/(sign-in-error|signed-out)\.html$/

test('Home opens and refreshes with the backend stopped and no cookies', async ({ page, context }) => {
  await context.clearCookies()
  const backendRequests: string[] = []
  const failures: string[] = []
  page.on('request', (request) => {
    if (backendPath.test(new URL(request.url()).pathname)) backendRequests.push(request.url())
  })
  page.on('requestfailed', (request) => failures.push(request.url()))
  page.on('response', (response) => {
    if (response.status() >= 400) failures.push(`${response.status()} ${response.url()}`)
  })

  await page.goto('/')
  await expect(page.getByRole('heading', { name: 'Welcome to Incident Copilot' })).toBeVisible()
  await page.reload()
  await expect(page.getByRole('heading', { name: 'Welcome to Incident Copilot' })).toBeVisible()

  expect(new URL(page.url()).pathname).toBe('/')
  expect(backendRequests).toEqual([])
  expect(failures).toEqual([])
})

test('an unknown URL shows a working home link and history restores each view', async ({ page }) => {
  await page.goto('/')
  await page.goto('/no/such/page')
  await expect(page.getByRole('heading', { name: "We couldn't find that page" })).toBeVisible()
  await page.reload()
  await expect(page.getByRole('heading', { name: "We couldn't find that page" })).toBeVisible()

  await page.getByRole('link', { name: 'Go to Home' }).click()
  await expect(page).toHaveURL('/')
  await expect(page.getByRole('heading', { name: 'Welcome to Incident Copilot' })).toBeVisible()

  await page.goBack()
  await expect(page).toHaveURL('/no/such/page')
  await expect(page.getByRole('heading', { name: "We couldn't find that page" })).toBeVisible()

  await page.goForward()
  await expect(page).toHaveURL('/')
  await expect(page.getByRole('heading', { name: 'Welcome to Incident Copilot' })).toBeVisible()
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

  test('sign-in redirects and backend pages bypass the SPA fallback', async ({ page }) => {
    const redirect = await page.request.get('/oauth2/authorization/keycloak', {
      headers: { Accept: 'text/html' },
      maxRedirects: 0,
    })
    expect(redirect.status()).toBe(302)
    expect(redirect.headers()['location']).toBe('http://identity-provider.invalid/auth')

    await page.goto('/sign-in-error.html')
    await expect(page.getByRole('heading', { name: 'Test backend sign-in error' })).toBeVisible()
  })
})
