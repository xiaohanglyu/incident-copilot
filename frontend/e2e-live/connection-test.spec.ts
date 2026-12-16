import { expect, test } from './fixtures'

type ConnectionTest = { outcome: string; models: { modelId: string; listed: boolean | null }[] }

test('an admin tests providers against the real backend and a non-admin cannot', async ({ signInAs }) => {
  const bob = await signInAs('bob')
  const alice = await signInAs('alice')
  const { page } = alice

  // The live test provider answers, and lists the one model it serves.
  await page.goto('/admin/model-providers/live-test')
  await page.getByRole('button', { name: 'Test connection' }).click()
  await expect(page.getByText('Connected', { exact: true })).toBeVisible()
  await expect(
    page.getByRole('list', { name: 'Configured models' }).getByRole('listitem').filter({ hasText: 'Live Test Chat' }),
  ).toContainText('Listed')

  // A host that never resolves is unreachable, and its key and address stay hidden.
  const unreachable = await alice.api.expect<ConnectionTest>(200, 'POST', '/api/v1/model-providers/live-primary/connection-tests')
  expect(unreachable.outcome).toBe('UNREACHABLE')
  expect(unreachable.models.map((model) => model.listed)).toEqual([null, null])
  expect(JSON.stringify(unreachable)).not.toContain('models.invalid')

  // A provider missing its key cannot be tested.
  await page.goto('/admin/model-providers/live-unkeyed')
  await expect(page.getByRole('button', { name: 'Test connection' })).toBeDisabled()
  const refused = await alice.api.send('POST', '/api/v1/model-providers/live-unkeyed/connection-tests')
  expect(refused.status()).toBe(409)

  // Bob is no admin: refused before any provider is contacted.
  expect((await bob.api.send('POST', '/api/v1/model-providers/live-test/connection-tests')).status()).toBe(403)
})
