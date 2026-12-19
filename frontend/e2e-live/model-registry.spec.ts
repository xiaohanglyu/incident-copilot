import { expect, inNavigation, test } from './fixtures'

const SYNTHETIC_KEY = process.env.SYNTHETIC_MODEL_KEY ?? ''
const denied = "You don't have access to this page"

test('an admin inspects the registry and never sees a key', async ({ signInAs }, testInfo) => {
  expect(SYNTHETIC_KEY, 'the runner sets SYNTHETIC_MODEL_KEY').not.toBe('')
  const alice = await signInAs('alice')
  const { page } = alice
  const registryBodies: string[] = []
  page.on('response', async (response) => {
    if (/\/api\/v1\/model/.test(response.url())) registryBodies.push(await response.text().catch(() => ''))
  })

  await inNavigation(page, testInfo, (navigation) => navigation.getByRole('link', { name: 'Model Registry' }).click())
  const table = page.getByRole('table', { name: 'Models' })
  // Three registry fixtures and live-test, the provider Project Chat calls.
  await expect(page.getByText('4 models')).toBeVisible()
  await expect(table.getByRole('row').filter({ hasText: 'live-primary-retired' })).toContainText('The model is disabled.')
  await expect(table.getByRole('row').filter({ hasText: 'live-unkeyed-chat' })).toContainText('The provider’s key is missing.')

  await page.getByLabel('Provider').selectOption('live-primary')
  await expect(page.getByText('2 models')).toBeVisible()
  await table.getByRole('link', { name: 'Live Primary Chat' }).click()
  await expect(page.getByRole('heading', { name: 'Live Primary Chat' })).toBeVisible()
  await expect(page.getByText('131,072 tokens')).toBeVisible()
  await expect(page.getByText('live-tokenizer')).toBeVisible()

  await page.getByRole('link', { name: 'Live Primary' }).click()
  await expect(page.getByRole('heading', { name: 'Live Primary' })).toBeVisible()
  await expect(page.getByText('Configured')).toBeVisible()

  expect(registryBodies.length).toBeGreaterThan(0)
  expect(registryBodies.join('\n')).not.toContain(SYNTHETIC_KEY)
  expect(registryBodies.join('\n')).not.toContain('models.invalid')
  expect(await page.content()).not.toContain(SYNTHETIC_KEY)
})

test('a non-admin sees no registry and the server refuses it', async ({ signInAs }, testInfo) => {
  const carol = await signInAs('carol')
  const { page } = carol

  await inNavigation(page, testInfo, async (navigation) => {
    await expect(navigation.getByRole('link', { name: 'Model Registry' })).toHaveCount(0)
    if (testInfo.project.use.isMobile) await page.keyboard.press('Escape')
  })
  for (const path of ['/admin/models', '/admin/models/live-primary-chat', '/admin/model-providers/live-primary']) {
    await page.goto(path)
    await expect(page.getByText(denied)).toBeVisible()
    await expect(page.getByText('Live Primary Chat')).toHaveCount(0)
  }

  for (const path of [
    '/api/v1/models',
    '/api/v1/models/live-primary-chat',
    '/api/v1/models/no-such-model',
    '/api/v1/model-providers',
    '/api/v1/model-providers/live-primary',
  ]) {
    expect((await carol.api.send('GET', path)).status(), path).toBe(403)
  }
  await carol.api.expect(200, 'GET', '/api/v1/me')
})
