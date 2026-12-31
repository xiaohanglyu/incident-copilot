import { createProject, expect, inNavigation, test, uniqueName } from './fixtures'

const SERVER_URL = process.env.LIVE_MCP_SERVER_URL ?? ''
const TOKEN = process.env.SYNTHETIC_MCP_TOKEN ?? ''

test('an owner fixes, tests, enables and upgrades a connection that others cannot reach', async ({ signInAs, restore }, testInfo) => {
  const alice = await signInAs('alice')
  const bob = await signInAs('bob')
  const carol = await signInAs('carol')
  const project = await createProject(alice, restore, uniqueName('MCP', testInfo), [bob])
  const other = await createProject(alice, restore, uniqueName('MCP other', testInfo), [carol])
  const templateSettings = { name: uniqueName('Template', testInfo), authenticationType: 'BEARER_TOKEN' }
  const template = await alice.api.expect<{ id: string }>(201, 'POST', '/api/v1/mcp-templates', templateSettings)
  restore(() => alice.api.expect(204, 'DELETE', `/api/v1/mcp-templates/${template.id}`))

  const { page } = bob
  await page.goto(`/projects/${project.id}`)
  await inNavigation(page, testInfo, (navigation) => navigation.getByRole('link', { name: 'MCP Servers' }).click())
  await page.getByRole('button', { name: 'Add connection' }).click()
  await page.getByRole('combobox', { name: 'Template' }).selectOption(template.id)
  await page.getByLabel('Name', { exact: true }).fill('Commits')
  await page.getByLabel('Server URL').fill(SERVER_URL)
  await page.getByLabel('Bearer token').fill('not-the-token')
  await page.getByRole('button', { name: 'Create', exact: true }).click()

  const settings = page.getByRole('region', { name: 'Current settings' })
  await expect(settings).toContainText('Untested')
  await page.getByRole('button', { name: 'Test connection' }).click()
  await expect(settings).toContainText('The server rejected the credentials.')
  await expect(page.getByRole('button', { name: 'Enable' })).toBeDisabled()

  await page.getByRole('button', { name: 'Edit' }).click()
  await page.getByLabel('Bearer token').fill(TOKEN)
  await page.getByRole('button', { name: 'Save' }).click()
  await expect(settings).toContainText('Untested')
  await page.getByRole('button', { name: 'Test connection' }).click()
  await expect(settings).toContainText('Test passed')
  await page.getByRole('button', { name: 'Enable' }).click()
  await page.getByRole('dialog').getByRole('button', { name: 'Enable' }).click()
  await expect(page.getByRole('button', { name: 'Disable' })).toBeVisible()

  await alice.api.expect(200, 'PUT', `/api/v1/mcp-templates/${template.id}`, {
    ...templateSettings,
    versionNumber: 1,
    headers: [{ name: 'X-Mode', defaultValue: 'readonly', isSecret: false }],
  })
  await page.reload()
  await page.getByRole('button', { name: 'Upgrade to version 2' }).click()
  await expect(page.getByLabel('Header value')).toHaveValue('readonly')
  await page.getByRole('button', { name: 'Test and upgrade' }).click()
  await expect(settings).toContainText('version 2')
  await expect(settings).toContainText('Enabled')
  await expect(settings).toContainText(SERVER_URL)

  const connectionId = new URL(page.url()).pathname.split('/').at(-1)
  const path = `/api/v1/projects/${project.id}/mcp-connections/${connectionId}`
  expect(await (await bob.api.send('GET', path)).text()).not.toContain(TOKEN)
  expect((await carol.api.send('POST', `${path}/test`)).status()).toBe(403)
  const throughOther = `/api/v1/projects/${other.id}/mcp-connections/${connectionId}`
  expect((await carol.api.send('GET', throughOther)).status()).toBe(404)

  await page.getByRole('button', { name: 'Delete' }).click()
  await page.getByRole('dialog').getByRole('button', { name: 'Delete' }).click()
  await expect(page.getByText('No MCP connections yet')).toBeVisible()
  expect((await bob.api.send('GET', path)).status()).toBe(404)
})
