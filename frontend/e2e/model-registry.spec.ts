import { expect, test } from '@playwright/test'
import { MockBackend, project, user, type MockModel } from './mock-backend'
import { expectNoHorizontalScroll, inNavigation, isPhone, press } from './viewport'

function registryBackend() {
  const alice = user('Alice Chen', { globalRoles: ['ADMIN'] })
  const bob = user('Bob Li')
  const backend = new MockBackend().addUser(alice, bob).addProject(project('Commerce', 'admin'), { [bob.id]: ['PROJECT_OWNER'] })
  backend.modelProviders.push(
    { id: 'primary', name: 'Primary', type: 'OPENAI_COMPATIBLE', enabled: true, credentialStatus: 'CONFIGURED' },
    { id: 'secondary', name: 'Secondary', type: 'OPENAI_COMPATIBLE', enabled: true, credentialStatus: 'MISSING' },
    { id: 'local', name: 'Local', type: 'OPENAI_COMPATIBLE', enabled: false, credentialStatus: 'NOT_REQUIRED' },
  )
  const model = (id: string, providerId: string, extra: Partial<MockModel> = {}): MockModel => ({
    id,
    providerId,
    name: 'shared-chat',
    displayName: `Chat ${id}`,
    contextWindow: 131072,
    maxOutputTokens: 8192,
    tokenizer: 'example-tokenizer',
    enabled: true,
    ...extra,
  })
  for (let index = 0; index < 11; index++) backend.models.push(model(`primary-${String(index).padStart(2, '0')}`, 'primary'))
  backend.models.push(
    model('primary-retired', 'primary', { enabled: false }),
    model('secondary-chat', 'secondary', { contextWindow: 32768, maxOutputTokens: 2048 }),
    model('local-small', 'local'),
  )
  return { backend, alice, bob }
}

test('an admin filters, pages and inspects models', async ({ page }, testInfo) => {
  const { backend, alice } = registryBackend()
  backend.signIn(alice)
  await backend.install(page)

  await page.goto('/')
  await inNavigation(page, testInfo, (navigation) => press(navigation.getByRole('link', { name: 'Model Registry' }), testInfo))
  await expect(page).toHaveURL('/admin/models')
  const table = page.getByRole('table', { name: 'Models' })
  await expect(page.getByText('14 models')).toBeVisible()
  await expect(table.getByRole('row').filter({ hasText: 'local-small' })).toContainText('The provider is disabled.')
  await expectNoHorizontalScroll(page)

  await page.getByLabel('Provider').selectOption('secondary')
  await expect(page).toHaveURL('/admin/models?providerId=secondary')
  await expect(table.getByRole('row').filter({ hasText: 'secondary-chat' })).toContainText('The provider’s key is missing.')

  await page.getByLabel('Provider').selectOption('primary')
  await expect(page).toHaveURL('/admin/models?providerId=primary')
  await expect(page.getByText('12 models')).toBeVisible()
  await press(page.getByRole('button', { name: /next/i }), testInfo)
  await expect(page).toHaveURL(/page=1/)
  const retired = table.getByRole('row').filter({ hasText: 'primary-retired' })
  await expect(retired).toContainText('The model is disabled.')

  await press(retired.getByRole('link', { name: 'Chat primary-retired' }), testInfo)
  await expect(page.getByRole('heading', { name: 'Chat primary-retired' })).toBeVisible()
  await expect(page.getByText('131,072 tokens')).toBeVisible()
  await expect(page.getByText('8,192 tokens')).toBeVisible()
  await expect(page.getByText('example-tokenizer')).toBeVisible()
  await expect(page.getByText('The model is disabled.')).toBeVisible()
  await expectNoHorizontalScroll(page)

  await press(page.getByRole('link', { name: 'Primary' }), testInfo)
  await expect(page.getByRole('heading', { name: 'Primary' })).toBeVisible()
  await expect(page.getByText('Configured')).toBeVisible()
  await press(page.getByRole('link', { name: 'Back to providers' }), testInfo)
  await expect(page.getByRole('table', { name: 'Providers' }).getByRole('row')).toHaveCount(4)
  await expectNoHorizontalScroll(page)
})

test('owners see no registry and cannot open it by URL', async ({ page }, testInfo) => {
  const { backend, bob } = registryBackend()
  backend.signIn(bob)
  await backend.install(page)

  await page.goto('/')
  await expect(page.getByRole('heading', { name: 'Welcome, Bob Li' })).toBeVisible()
  await inNavigation(page, testInfo, async (navigation) => {
    await expect(navigation.getByRole('link', { name: 'Model Registry' })).toHaveCount(0)
    if (isPhone(testInfo)) await page.keyboard.press('Escape')
  })
  for (const path of ['/admin/models', '/admin/models/primary-00', '/admin/model-providers/primary']) {
    await page.goto(path)
    await expect(page.getByText("You don't have access to this page")).toBeVisible()
    await expect(page.getByText('Chat primary-00')).toHaveCount(0)
  }
})
