import { expect, test } from '@playwright/test'
import { MockBackend, project, user } from './mock-backend'
import { expectNoHorizontalScroll, inNavigation, press } from './viewport'

const denied = "You don't have access to this page"

function connectionsBackend() {
  const frank = user('Frank Ode')
  const erin = user('Erin Poe')
  const commerce = project('Commerce', 'admin')
  const backend = new MockBackend()
    .addUser(frank, erin)
    .addProject(commerce, { [frank.id]: ['PROJECT_OWNER'], [erin.id]: ['ON_CALL_ENGINEER'] })
  const github = backend.addMcpTemplate('GitHub', {
    defaultUrl: 'https://api.githubcopilot.com/mcp/readonly',
    authenticationType: 'BEARER_TOKEN',
  })
  return { backend, frank, erin, commerce, github }
}

test('an owner adds, tests, enables, upgrades and deletes a connection', async ({ page }, testInfo) => {
  const { backend, frank, commerce, github } = connectionsBackend()
  backend.signIn(frank)
  await backend.install(page)

  await page.goto(`/projects/${commerce.id}`)
  await inNavigation(page, testInfo, (navigation) => press(navigation.getByRole('link', { name: 'MCP Servers' }), testInfo))
  await press(page.getByRole('button', { name: 'Add connection' }), testInfo)
  await page.getByRole('combobox', { name: 'Template' }).selectOption(github.id)
  await expect(page.getByLabel('Server URL')).toHaveValue('https://api.githubcopilot.com/mcp/readonly')
  await page.getByLabel('Bearer token').fill('synthetic-token')
  await expectNoHorizontalScroll(page)
  await press(page.getByRole('button', { name: 'Create', exact: true }), testInfo)

  const settings = page.getByRole('region', { name: 'Current settings' })
  await expect(settings).toContainText('Untested')
  await expect(page.getByRole('button', { name: 'Enable' })).toBeDisabled()
  await press(page.getByRole('button', { name: 'Test connection' }), testInfo)
  await expect(settings).toContainText('Test passed')
  await press(page.getByRole('button', { name: 'Enable' }), testInfo)
  await press(page.getByRole('dialog').getByRole('button', { name: 'Enable' }), testInfo)
  await expect(page.getByRole('button', { name: 'Disable' })).toBeVisible()
  await expectNoHorizontalScroll(page)

  github.versions.unshift({
    ...github.versions[0]!,
    versionNumber: 2,
    headers: [{ name: 'X-MCP-Toolsets', defaultValue: 'repos', isSecret: false }],
  })
  await page.reload()
  await press(page.getByRole('button', { name: 'Upgrade to version 2' }), testInfo)
  await expect(page.getByLabel('Header value')).toHaveValue('repos')
  await press(page.getByRole('button', { name: 'Test and upgrade' }), testInfo)
  await expect(settings).toContainText('GitHub, version 2')
  await expect(settings).toContainText('X-MCP-Toolsets repos')
  await expect(settings).toContainText('Enabled')

  await press(page.getByRole('button', { name: 'Delete' }), testInfo)
  await press(page.getByRole('dialog').getByRole('button', { name: 'Delete' }), testInfo)
  await expect(page.getByText('No MCP connections yet')).toBeVisible()
})

test('a failed test shows its reason and leaves the connection disabled', async ({ page }, testInfo) => {
  const { backend, frank, commerce, github } = connectionsBackend()
  backend.mcpTestFailure = 'The server rejected the credentials.'
  backend.signIn(frank)
  await backend.install(page)

  await page.goto(`/projects/${commerce.id}/mcp-servers`)
  await press(page.getByRole('button', { name: 'Add connection' }), testInfo)
  await page.getByRole('combobox', { name: 'Template' }).selectOption(github.id)
  await page.getByLabel('Bearer token').fill('synthetic-token')
  await press(page.getByRole('button', { name: 'Create', exact: true }), testInfo)
  await press(page.getByRole('button', { name: 'Test connection' }), testInfo)

  await expect(page.getByRole('region', { name: 'Current settings' })).toContainText('The server rejected the credentials.')
  await expect(page.getByRole('button', { name: 'Enable' })).toBeDisabled()
  await press(page.getByRole('link', { name: 'Back to MCP servers' }), testInfo)
  await expect(page.getByRole('table', { name: 'MCP connections' })).toContainText('Test failed')
  await expectNoHorizontalScroll(page)
})

test('an on-call engineer has no way to the connections', async ({ page }, testInfo) => {
  const { backend, erin, commerce } = connectionsBackend()
  backend.signIn(erin)
  await backend.install(page)

  await page.goto(`/projects/${commerce.id}/mcp-servers`)
  await expect(page.getByText(denied)).toBeVisible()
  await inNavigation(page, testInfo, (navigation) =>
    expect(navigation.getByRole('link', { name: 'MCP Servers' })).toHaveCount(0),
  )
})
