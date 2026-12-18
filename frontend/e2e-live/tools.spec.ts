import { createProject, expect, expectNoGrants, inNavigation, test, uniqueName } from './fixtures'

const denied = "You don't have access to this page"
const BUILT_IN_TOOLS = ['calculate', 'convert_timestamp', 'get_current_time', 'get_incident', 'get_incident_timeline', 'search_incidents']

test('an admin inspects every built-in tool in the global catalog', async ({ signInAs }, testInfo) => {
  const alice = await signInAs('alice')
  const { page } = alice

  // Alice may also see a project's Tools link, so pick the administration one.
  await inNavigation(page, testInfo, (navigation) => navigation.locator('a[href="/admin/tools"]').click())
  await expect(page).toHaveURL('/admin/tools')
  await expect(page.getByText('6 tools')).toBeVisible()
  const table = page.getByRole('table', { name: 'Tools' })
  for (const name of BUILT_IN_TOOLS) {
    await expect(table.getByRole('row').filter({ hasText: name }).first()).toContainText('Read-only')
  }

  await page.getByRole('button', { name: 'Show inputs and permissions of search_incidents' }).click()
  await expect(page.getByRole('region', { name: 'Inputs of search_incidents' })).toContainText('query string, required')
  await expect(page.getByRole('region', { name: 'Permissions of search_incidents' })).toContainText(
    'VIEW_INCIDENT on each returned incident',
  )
})

test('project tools follow the caller’s current grants in the UI and on the server', async ({ signInAs, restore }, testInfo) => {
  const carol = await signInAs('carol')
  const dave = await signInAs('dave')
  const bob = await signInAs('bob')
  const alice = await signInAs('alice')
  const owned = await createProject(alice, restore, uniqueName('Tools', testInfo), [bob])
  const viewed = await createProject(alice, restore, uniqueName('Tools viewed', testInfo), [dave])
  await alice.api.expect(201, 'POST', `/api/v1/projects/${viewed.id}/members`, { userId: bob.id, roles: ['STAKEHOLDER'] })
  await alice.api.expect(201, 'POST', `/api/v1/projects/${owned.id}/members`, { userId: carol.id, roles: ['ON_CALL_ENGINEER'] })
  restore(async () => {
    const response = await alice.api.send('DELETE', `/api/v1/projects/${owned.id}/members/${carol.id}`)
    expect([204, 404], 'remove Carol').toContain(response.status())
    await expectNoGrants(carol)
  })

  // An admin without membership opens the project's list.
  await alice.page.goto(`/projects/${owned.id}/tools`)
  await expect(alice.page.getByText('6 tools')).toBeVisible()

  // The owner sees the project's tools, then switches to a project where he is only a stakeholder.
  const { page } = bob
  await page.goto(`/projects/${owned.id}/tools`)
  await expect(page.getByText('6 tools')).toBeVisible()
  await inNavigation(page, testInfo, (navigation) => navigation.getByLabel('Current project').selectOption(viewed.id))
  await expect(page).toHaveURL(`/projects/${viewed.id}`)
  await expect(page.getByText('get_current_time')).toHaveCount(0)
  await inNavigation(page, testInfo, async (navigation) => {
    await expect(navigation.getByRole('link', { name: 'Overview' })).toBeVisible()
    await expect(navigation.getByRole('link', { name: 'Tools' })).toHaveCount(0)
    if (testInfo.project.use.isMobile) await page.keyboard.press('Escape')
  })
  await page.goto(`/projects/${viewed.id}/tools`)
  await expect(page.getByText(denied)).toBeVisible()
  await page.goto('/admin/tools')
  await expect(page.getByText(denied)).toBeVisible()
  expect((await bob.api.send('GET', `/api/v1/projects/${viewed.id}/tools`)).status()).toBe(403)
  expect((await bob.api.send('GET', '/api/v1/tools')).status()).toBe(403)

  // The on-call engineer loses the list on the next request once her role is removed.
  await carol.page.goto(`/projects/${owned.id}/tools`)
  await expect(carol.page.getByText('6 tools')).toBeVisible()
  expect((await carol.api.send('GET', '/api/v1/tools')).status()).toBe(403)
  await alice.api.expect(204, 'DELETE', `/api/v1/projects/${owned.id}/members/${carol.id}`)
  expect((await carol.api.send('GET', `/api/v1/projects/${owned.id}/tools`)).status()).toBe(403)
  await carol.page.reload()
  await expect(carol.page.getByText(denied)).toBeVisible()
  await expect(carol.page.getByRole('table', { name: 'Tools' })).toHaveCount(0)
})

test('the assigned investigator tests arithmetic without changing chat or timeline', async ({ signInAs, restore }, testInfo) => {
  const alice = await signInAs('alice')
  const bob = await signInAs('bob')
  const project = await createProject(alice, restore, uniqueName('Test tool', testInfo), [bob])
  const incidents = `/api/v1/projects/${project.id}/incidents`
  const incident = await bob.api.expect<{ id: string }>(201, 'POST', incidents, {
    title: 'Checkout delays', description: 'Slow payments', severity: 'SEV2',
  })
  const path = `${incidents}/${incident.id}`
  await bob.api.expect(200, 'PATCH', `${path}/status`, { status: 'INVESTIGATING', version: 1 })
  const chat = await bob.api.expect<{ id: string }>(201, 'POST', `${path}/investigation-sessions`, {
    title: 'Payments', modelId: 'live-test-chat',
  })
  const messages = `${path}/investigation-sessions/${chat.id}/messages`
  const timeline = await bob.api.expect(200, 'GET', `${path}/timeline`)
  const history = await bob.api.expect(200, 'GET', messages)

  const { page } = bob
  await page.goto(`/projects/${project.id}/tools`)
  await page.getByRole('button', { name: 'Show inputs and permissions of calculate' }).click()
  await page.getByRole('button', { name: 'Test Tool' }).click()
  await page.getByLabel('Investigation incident').selectOption(incident.id)
  await page.getByLabel('Investigation session').selectOption(chat.id)
  await page.getByLabel('expression').fill('2 + 3 * 4')
  await page.getByRole('button', { name: 'Run tool' }).click()
  await expect(page.getByRole('dialog').locator('pre')).toHaveText('14')
  await expect(page.getByText(/Result · \d+ ms/)).toBeVisible()
  expect(await bob.api.expect(200, 'GET', messages)).toEqual(history)
  expect(await bob.api.expect(200, 'GET', `${path}/timeline`)).toEqual(timeline)
})
