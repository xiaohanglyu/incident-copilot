import { expect, inNavigation, test, uniqueName } from './fixtures'

const TEMPLATES = '/api/v1/mcp-templates'

test('an admin saves a new template version and a project owner is refused', async ({ signInAs, restore }, testInfo) => {
  const alice = await signInAs('alice')
  const bob = await signInAs('bob')
  const { page } = alice
  const name = uniqueName('Template', testInfo)

  await inNavigation(page, testInfo, (navigation) => navigation.getByRole('link', { name: 'MCP Templates' }).click())
  await expect(page.getByRole('link', { name: 'GitHub', exact: true })).toBeVisible()
  await page.getByRole('button', { name: 'Create template' }).click()
  await page.getByRole('textbox', { name: 'Name', exact: true }).fill(name)
  await page.getByRole('textbox', { name: 'Description' }).fill('Original settings')
  await page.getByRole('combobox', { name: 'Authentication' }).selectOption('BEARER_TOKEN')
  await page.getByRole('button', { name: 'Create', exact: true }).click()
  await expect(page.getByRole('heading', { name })).toBeVisible()
  const path = `${TEMPLATES}/${new URL(page.url()).pathname.split('/').at(-1)}`
  restore(async () => {
    expect([204, 404], 'delete the template').toContain((await alice.api.send('DELETE', path)).status())
  })

  await page.getByRole('button', { name: 'Edit' }).click()
  await page.getByRole('textbox', { name: 'Description' }).fill('Edited settings')
  await page.getByRole('button', { name: 'Save new version' }).click()
  await expect(page.getByRole('region', { name: 'Current settings' })).toContainText('Version 2')

  await page.reload()
  await expect(page.getByRole('region', { name: 'Current settings' })).toContainText('Edited settings')
  await page.getByRole('button', { name: 'Show settings of version 1' }).click()
  await expect(page.getByRole('region', { name: 'Settings of version 1' })).toContainText('Original settings')

  await bob.page.goto('/admin/mcp-templates')
  await expect(bob.page.getByText("You don't have access to this page")).toBeVisible()
  expect((await bob.api.send('GET', TEMPLATES)).status()).toBe(403)
  expect((await bob.api.send('DELETE', path)).status()).toBe(403)

  await page.getByRole('button', { name: 'Delete' }).click()
  await page.getByRole('dialog').getByRole('button', { name: 'Delete' }).click()
  await expect(page).toHaveURL('/admin/mcp-templates')
  expect((await alice.api.send('GET', path)).status()).toBe(404)
})
