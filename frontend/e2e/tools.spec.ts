import { expect, test } from '@playwright/test'
import { MockBackend, project, user, type MockTool } from './mock-backend'
import { expectNoHorizontalScroll, inNavigation, isPhone, press } from './viewport'

const denied = "You don't have access to this page"
const CONTINUE = { permission: 'CONTINUE_INVESTIGATION', target: 'CURRENT_INCIDENT' }
const VIEW = { permission: 'VIEW_INCIDENT', target: 'RETURNED_INCIDENTS' }

function tool(name: string, available: boolean, properties: Record<string, unknown>, required: string[], permissions = [CONTINUE]): MockTool {
  return {
    name,
    description: `Does ${name.replaceAll('_', ' ')}.`,
    source: 'BUILT_IN',
    riskLevel: 'READ_ONLY',
    available,
    inputSchema: { type: 'object', properties, required, additionalProperties: false },
    requiredPermissions: permissions,
  }
}

function toolsBackend() {
  const alice = user('Alice Chen', { globalRoles: ['ADMIN'] })
  const frank = user('Frank Ode')
  const olga = user('Olga Park')
  const commerce = project('Commerce', 'admin')
  const billing = project('Billing', 'admin')
  const backend = new MockBackend()
    .addUser(alice, frank, olga)
    .addProject(commerce, { [frank.id]: ['PROJECT_OWNER'], [olga.id]: ['ON_CALL_ENGINEER'] })
    .addProject(billing, { [frank.id]: ['STAKEHOLDER'] })
  backend.tools.push(
    tool('calculate', false, { expression: { type: 'string' } }, ['expression']),
    tool('get_current_time', true, { timeZone: { type: 'string', description: 'An IANA time zone name.' } }, []),
    tool(
      'get_incident_timeline',
      true,
      { incidentId: { type: 'string' }, page: { type: 'integer' }, size: { type: 'integer' } },
      ['incidentId'],
      [CONTINUE, VIEW],
    ),
  )
  return { backend, alice, frank, olga, commerce, billing }
}

test('an admin inspects every tool, including an unavailable one', async ({ page }, testInfo) => {
  const { backend, alice } = toolsBackend()
  backend.signIn(alice)
  await backend.install(page)

  await page.goto('/')
  await inNavigation(page, testInfo, (navigation) => press(navigation.getByRole('link', { name: 'Tools' }), testInfo))
  await expect(page).toHaveURL('/admin/tools')
  const table = page.getByRole('table', { name: 'Tools' })
  await expect(page.getByText('3 tools')).toBeVisible()
  const calculate = table.getByRole('row').filter({ hasText: 'calculate' })
  await expect(calculate).toContainText('Unavailable')
  await expect(calculate).toContainText('Built-in')
  await expect(calculate).toContainText('Read-only')

  await press(page.getByRole('button', { name: 'Show inputs and permissions of get_incident_timeline' }), testInfo)
  await expect(page.getByRole('region', { name: 'Inputs of get_incident_timeline' })).toContainText('incidentId string, required')
  await expect(page.getByRole('region', { name: 'Inputs of get_incident_timeline' })).toContainText('page integer, optional')
  await expect(page.getByRole('region', { name: 'Permissions of get_incident_timeline' })).toContainText(
    'VIEW_INCIDENT on each returned incident',
  )
  await expectNoHorizontalScroll(page)
})

test('an owner sees only the project’s available tools and cannot open the global catalog', async ({ page }, testInfo) => {
  const { backend, frank, commerce } = toolsBackend()
  backend.signIn(frank)
  await backend.install(page)

  await page.goto(`/projects/${commerce.id}`)
  await inNavigation(page, testInfo, async (navigation) => {
    await expect(navigation.getByRole('link', { name: 'Tools' })).toHaveCount(1)
    await press(navigation.getByRole('link', { name: 'Tools' }), testInfo)
  })
  await expect(page).toHaveURL(`/projects/${commerce.id}/tools`)
  await expect(page.getByText('2 tools')).toBeVisible()
  await expect(page.getByText('calculate')).toHaveCount(0)

  await press(page.getByRole('button', { name: 'Show inputs and permissions of get_current_time' }), testInfo)
  await expect(page.getByRole('region', { name: 'Inputs of get_current_time' })).toContainText('timeZone string, optional')

  await page.goto('/admin/tools')
  await expect(page.getByText(denied)).toBeVisible()
  await expect(page.getByRole('table', { name: 'Tools' })).toHaveCount(0)
})

test('switching to a project with stakeholder access clears the previous project’s tools', async ({ page }, testInfo) => {
  const { backend, frank, commerce, billing } = toolsBackend()
  backend.signIn(frank)
  await backend.install(page)

  await page.goto(`/projects/${commerce.id}/tools`)
  await expect(page.getByRole('table', { name: 'Tools' })).toBeVisible()
  await inNavigation(page, testInfo, (navigation) => navigation.getByLabel('Current project').selectOption(billing.id))

  await expect(page).toHaveURL(`/projects/${billing.id}`)
  await expect(page.getByText('get_current_time')).toHaveCount(0)
  await inNavigation(page, testInfo, async (navigation) => {
    await expect(navigation.getByRole('link', { name: 'Overview' })).toBeVisible()
    await expect(navigation.getByRole('link', { name: 'Tools' })).toHaveCount(0)
    if (isPhone(testInfo)) await page.keyboard.press('Escape')
  })

  await page.goto(`/projects/${billing.id}/tools`)
  await expect(page.getByText(denied)).toBeVisible()
  await expect(page.getByText('get_current_time')).toHaveCount(0)
})

test('an on-call engineer loses the project’s tools on the next request once their role is removed', async ({ page }, testInfo) => {
  const { backend, olga, commerce } = toolsBackend()
  backend.signIn(olga)
  await backend.install(page)

  await page.goto(`/projects/${commerce.id}/tools`)
  await expect(page.getByText('2 tools')).toBeVisible()
  await page.goto('/admin/tools')
  await expect(page.getByText(denied)).toBeVisible()

  await page.goto(`/projects/${commerce.id}/tools`)
  await expect(page.getByText('2 tools')).toBeVisible()
  backend.members.get(commerce.id)!.set(olga.id, ['STAKEHOLDER'])
  await inNavigation(page, testInfo, (navigation) => press(navigation.getByRole('link', { name: 'Overview' }), testInfo))
  await inNavigation(page, testInfo, (navigation) => press(navigation.getByRole('link', { name: 'Tools' }), testInfo))

  await expect(page.getByText(denied)).toBeVisible()
  await expect(page.getByRole('table', { name: 'Tools' })).toHaveCount(0)
})

test('a project without available tools shows an empty list', async ({ page }) => {
  const { backend, frank, commerce } = toolsBackend()
  backend.tools.splice(0, backend.tools.length, tool('calculate', false, {}, []))
  backend.signIn(frank)
  await backend.install(page)

  await page.goto(`/projects/${commerce.id}/tools`)
  await expect(page.getByText('No tools are available in this project')).toBeVisible()
  await expect(page.getByRole('table', { name: 'Tools' })).toHaveCount(0)
})
