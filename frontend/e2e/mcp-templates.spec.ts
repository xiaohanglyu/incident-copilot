import { expect, test } from '@playwright/test'
import { MockBackend, project, user } from './mock-backend'
import { expectNoHorizontalScroll, inNavigation, press } from './viewport'

const denied = "You don't have access to this page"

function templatesBackend() {
  const alice = user('Alice Chen', { globalRoles: ['ADMIN'] })
  const frank = user('Frank Ode')
  const commerce = project('Commerce', 'admin')
  const backend = new MockBackend().addUser(alice, frank).addProject(commerce, { [frank.id]: ['PROJECT_OWNER'] })
  backend.addMcpTemplate('GitHub', {
    description: 'Read-only access to GitHub through its hosted MCP server.',
    defaultUrl: 'https://api.githubcopilot.com/mcp/readonly',
    authenticationType: 'BEARER_TOKEN',
  })
  return { backend, alice, frank }
}

test('an admin edits the GitHub template and reads its original version', async ({ page }, testInfo) => {
  const { backend, alice } = templatesBackend()
  backend.signIn(alice)
  await backend.install(page)

  await page.goto('/')
  await inNavigation(page, testInfo, (navigation) => press(navigation.getByRole('link', { name: 'MCP Templates' }), testInfo))
  await expect(page).toHaveURL('/admin/mcp-templates')
  await expect(page.getByRole('table', { name: 'MCP templates' })).toContainText('Bearer token')
  await expectNoHorizontalScroll(page)

  await press(page.getByRole('link', { name: 'GitHub', exact: true }), testInfo)
  await press(page.getByRole('button', { name: 'Edit' }), testInfo)
  await page.getByRole('textbox', { name: 'Description' }).fill('Repositories only.')
  await press(page.getByRole('button', { name: 'Add header' }), testInfo)
  await page.getByRole('textbox', { name: 'Header name' }).fill('X-MCP-Toolsets')
  await page.getByRole('textbox', { name: 'Default value' }).fill('repos')
  await press(page.getByRole('button', { name: 'Save new version' }), testInfo)

  const settings = page.getByRole('region', { name: 'Current settings' })
  await expect(settings).toContainText('Version 2')
  await expect(settings).toContainText('X-MCP-Toolsets default repos')
  await press(page.getByRole('button', { name: 'Show settings of version 1' }), testInfo)
  const original = page.getByRole('region', { name: 'Settings of version 1' })
  await expect(original).toContainText('Read-only access to GitHub')
  await expect(original.getByRole('textbox')).toHaveCount(0)
  await expectNoHorizontalScroll(page)
})

test('an admin creates, disables and deletes a template', async ({ page }, testInfo) => {
  const { backend, alice } = templatesBackend()
  backend.signIn(alice)
  await backend.install(page)

  await page.goto('/admin/mcp-templates')
  await press(page.getByRole('button', { name: 'Create template' }), testInfo)
  await page.getByRole('textbox', { name: 'Name', exact: true }).fill('Grafana')
  await page.getByRole('combobox', { name: 'Authentication' }).selectOption('API_KEY')
  await press(page.getByRole('button', { name: 'Create', exact: true }), testInfo)

  await expect(page.getByRole('heading', { name: 'Grafana' })).toBeVisible()
  await press(page.getByRole('button', { name: 'Disable' }), testInfo)
  await press(page.getByRole('dialog').getByRole('button', { name: 'Disable' }), testInfo)
  await expect(page.getByRole('region', { name: 'Current settings' })).toContainText('Disabled')

  await press(page.getByRole('button', { name: 'Delete' }), testInfo)
  await press(page.getByRole('dialog').getByRole('button', { name: 'Delete' }), testInfo)
  await expect(page).toHaveURL('/admin/mcp-templates')
  await expect(page.getByRole('link', { name: 'GitHub', exact: true })).toBeVisible()
  await expect(page.getByRole('link', { name: 'Grafana', exact: true })).toHaveCount(0)
})

test('a project owner has no way to the templates', async ({ page }, testInfo) => {
  const { backend, frank } = templatesBackend()
  backend.signIn(frank)
  await backend.install(page)

  await page.goto('/admin/mcp-templates')
  await expect(page.getByText(denied)).toBeVisible()
  await inNavigation(page, testInfo, (navigation) =>
    expect(navigation.getByRole('link', { name: 'MCP Templates' })).toHaveCount(0),
  )
})
