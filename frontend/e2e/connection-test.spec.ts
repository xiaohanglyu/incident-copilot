import { expect, test } from '@playwright/test'
import { MockBackend, user, type MockModel } from './mock-backend'
import { expectNoHorizontalScroll, press } from './viewport'

function connectionBackend() {
  const alice = user('Alice Chen', { globalRoles: ['ADMIN'] })
  const backend = new MockBackend().addUser(alice)
  backend.modelProviders.push(
    { id: 'local', name: 'Local llama', type: 'OPENAI_COMPATIBLE', enabled: true, credentialStatus: 'NOT_REQUIRED' },
    { id: 'off', name: 'Off', type: 'OPENAI_COMPATIBLE', enabled: false, credentialStatus: 'NOT_REQUIRED' },
  )
  const model = (id: string, name: string): MockModel => ({
    id,
    providerId: 'local',
    name,
    displayName: `Chat ${id}`,
    contextWindow: 131072,
    maxOutputTokens: 131072,
    tokenizer: 'gemma-4',
    enabled: true,
  })
  backend.models.push(model('local-gemma', 'gemma-4-26b-q4_k_m.gguf'), model('local-other', 'other.gguf'))
  backend.listedModelNames.add('gemma-4-26b-q4_k_m.gguf')
  backend.signIn(alice)
  return backend
}

test('an admin tests a provider and sees which models it lists', async ({ page }, testInfo) => {
  const backend = connectionBackend()
  await backend.install(page)

  await page.goto('/admin/model-providers/local')
  await expect(page.getByText(/Based on configuration only/)).toBeVisible()
  await press(page.getByRole('button', { name: 'Test connection' }), testInfo)

  await expect(page.getByText('Connected', { exact: true })).toBeVisible()
  const listings = page.getByRole('list', { name: 'Configured models' })
  await expect(listings.getByRole('listitem').filter({ hasText: 'Chat local-gemma' })).toContainText('Listed')
  await expect(listings.getByRole('listitem').filter({ hasText: 'Chat local-other' })).toContainText('Not listed')
  await expectNoHorizontalScroll(page)
  expect(backend.connectionTestCount).toBe(1)

  // Nothing is kept: a reload starts untested.
  await page.reload()
  await expect(page.getByText(/Not tested yet/)).toBeVisible()
})

test('a model page explains a timeout, and a disabled provider cannot be tested', async ({ page }, testInfo) => {
  const backend = connectionBackend()
  backend.connectionOutcome = 'TIMEOUT'
  await backend.install(page)

  await page.goto('/admin/models/local-gemma')
  await press(page.getByRole('button', { name: 'Test connection' }), testInfo)
  await expect(page.getByText('Timed out')).toBeVisible()
  await expect(page.getByText(/the machine is awake/)).toBeVisible()
  await expect(page.getByText(/unknown until the provider answers/)).toBeVisible()
  await expect(page.getByRole('button', { name: 'Test again' })).toBeEnabled()
  await expectNoHorizontalScroll(page)

  await page.goto('/admin/model-providers/off')
  await expect(page.getByRole('button', { name: 'Test connection' })).toBeDisabled()
  await expect(page.getByText('The provider can be tested once it is enabled and has its key.')).toBeVisible()
  expect(backend.connectionTestCount).toBe(1)
})
