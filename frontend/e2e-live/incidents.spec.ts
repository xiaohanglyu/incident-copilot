import { createProject, expect, inNavigation, test, uniqueName } from './fixtures'

type Incident = { id: string; incidentNumber: string; status: string; version: number }

const denied = "You don't have access to this page"

test('an on-call engineer reports an incident and an owner moves it on without taking it over', async ({ signInAs, restore }, testInfo) => {
  const bob = await signInAs('bob')
  const carol = await signInAs('carol')
  const dave = await signInAs('dave')
  const alice = await signInAs('alice')
  const project = await createProject(alice, restore, uniqueName('Incidents', testInfo), [bob])
  await bob.api.expect(201, 'POST', `/api/v1/projects/${project.id}/members`, { userId: carol.id, roles: ['ON_CALL_ENGINEER'] })
  await bob.api.expect(201, 'POST', `/api/v1/projects/${project.id}/members`, { userId: dave.id, roles: ['STAKEHOLDER'] })
  const title = `Checkout returns 502 on ${testInfo.project.name}`

  // Carol reports it in the UI, without a service or start time.
  await carol.page.goto(`/projects/${project.id}`)
  await inNavigation(carol.page, testInfo, (navigation) => navigation.getByRole('link', { name: 'Incidents' }).click())
  await carol.page.getByRole('link', { name: 'New Incident' }).click()
  await expect(carol.page.getByRole('heading', { name: 'New Incident', level: 1 })).toBeVisible()
  await carol.page.getByLabel('Title', { exact: true }).fill(title)
  await carol.page.getByLabel('Severity').selectOption('SEV2')
  await carol.page.getByLabel('Description').fill('Customers cannot pay.')
  const created = carol.page.waitForResponse(
    (response) => response.url().endsWith(`/api/v1/projects/${project.id}/incidents`) && response.request().method() === 'POST',
  )
  await carol.page.getByRole('button', { name: 'Report incident' }).click()
  const incident = (await (await created).json()) as Incident
  await expect(carol.page.getByRole('heading', { name: title })).toBeVisible()
  await expect(carol.page.getByText('The investigation has not started.')).toBeVisible()

  // Bob finds it by number and moves it through investigation to resolution.
  await bob.page.goto(`/projects/${project.id}/incidents`)
  await bob.page.getByLabel('Search by incident number or title').fill(incident.incidentNumber)
  await bob.page.getByRole('button', { name: 'Search' }).click()
  await bob.page.getByRole('link', { name: new RegExp(incident.incidentNumber) }).click()
  const actions = bob.page.getByRole('group', { name: 'Incident actions' })
  await actions.getByRole('button', { name: 'Start Investigation' }).click()
  await bob.page.getByRole('dialog').getByRole('button', { name: 'Start Investigation' }).click()
  await expect(bob.page.getByText('Changed status from Open to Investigating')).toBeVisible()
  await actions.getByRole('button', { name: 'Confirm Resolution' }).click()
  await bob.page.getByRole('dialog').getByRole('button', { name: 'Confirm Resolution' }).click()
  await expect(bob.page.getByText('Changed status from Investigating to Resolved')).toBeVisible()

  // Carol reloads: she is still the investigator, and the timeline shows Bob's changes in order.
  await carol.page.reload()
  await expect(carol.page.getByRole('heading', { name: title })).toBeVisible()
  const details = carol.page.getByRole('region', { name: 'Details' })
  await expect(details.getByText('Carol Diaz').first()).toBeVisible()
  const timeline = carol.page.getByRole('list', { name: 'Incident timeline' }).getByRole('listitem')
  await expect(timeline).toHaveCount(3)
  await expect(timeline.nth(0)).toContainText('Reported the incident')
  await expect(timeline.nth(0)).toContainText('Carol Diaz')
  await expect(timeline.nth(1)).toContainText('Changed status from Open to Investigating')
  await expect(timeline.nth(1)).toContainText('Bob Li')
  await expect(timeline.nth(2)).toContainText('Changed status from Investigating to Resolved')
  const stored = await carol.api.expect<Incident & { investigator: { id: string } }>(
    200,
    'GET',
    `/api/v1/projects/${project.id}/incidents/${incident.id}`,
  )
  expect(stored.status).toBe('RESOLVED')
  expect(stored.investigator.id).toBe(carol.id)

  // Dave, a stakeholder with no incident grant, sees none, in the UI and from the server.
  await dave.page.goto(`/projects/${project.id}/incidents`)
  await expect(dave.page.getByText('No incidents yet')).toBeVisible()
  await expect(dave.page.getByRole('link', { name: 'New Incident' })).toHaveCount(0)
  await dave.page.goto(`/projects/${project.id}/incidents/${incident.id}`)
  await expect(dave.page.getByText(denied)).toBeVisible()
  await expect(dave.page.getByText(title)).toHaveCount(0)
  expect((await dave.api.send('GET', `/api/v1/projects/${project.id}/incidents/${incident.id}`)).status()).toBe(403)
})

test('an incident stays inside its project for people from another project', async ({ signInAs, restore }, testInfo) => {
  const bob = await signInAs('bob')
  const dave = await signInAs('dave')
  const alice = await signInAs('alice')
  const project = await createProject(alice, restore, uniqueName('Home', testInfo), [bob])
  const other = await createProject(alice, restore, uniqueName('Elsewhere', testInfo), [dave])
  const incident = await bob.api.expect<Incident>(201, 'POST', `/api/v1/projects/${project.id}/incidents`, {
    title: 'Search is slow',
    description: 'p99 above 3s',
    severity: 'SEV3',
  })
  const ownPath = `/api/v1/projects/${project.id}/incidents/${incident.id}`
  const throughOther = `/api/v1/projects/${other.id}/incidents/${incident.id}`

  // Dave owns another project: the incident is absent from it and refused in its own.
  expect((await dave.api.send('GET', throughOther)).status()).toBe(404)
  expect((await dave.api.send('PATCH', `${throughOther}/status`, { status: 'INVESTIGATING', version: 1 })).status()).toBe(404)
  expect((await dave.api.send('GET', ownPath)).status()).toBe(403)
  expect((await dave.api.send('GET', `${ownPath}/timeline`)).status()).toBe(403)
  expect((await dave.api.send('PATCH', `${ownPath}/status`, { status: 'INVESTIGATING', version: 1 })).status()).toBe(403)
  const list = await dave.api.expect<{ totalElements: number }>(
    200,
    'GET',
    `/api/v1/projects/${other.id}/incidents?query=${incident.incidentNumber}`,
  )
  expect(list.totalElements).toBe(0)

  // The same in the UI, from a direct link.
  await dave.page.goto(`/projects/${other.id}/incidents/${incident.id}`)
  await expect(dave.page.getByText('Incident not found')).toBeVisible()
  await dave.page.goto(`/projects/${project.id}/incidents/${incident.id}`)
  await expect(dave.page.getByText(denied)).toBeVisible()
  await expect(dave.page.getByText('Search is slow')).toHaveCount(0)

  const unchanged = await bob.api.expect<Incident>(200, 'GET', ownPath)
  expect(unchanged.status).toBe('OPEN')
  expect(unchanged.version).toBe(1)
})

test('an owner cancels a duplicate report with a reason, and nobody can move it again', async ({ signInAs, restore }, testInfo) => {
  const bob = await signInAs('bob')
  const alice = await signInAs('alice')
  const project = await createProject(alice, restore, uniqueName('Duplicates', testInfo), [bob])
  const incident = await bob.api.expect<Incident>(201, 'POST', `/api/v1/projects/${project.id}/incidents`, {
    title: 'Checkout returns 502 (again)',
    description: 'Same as the report from five minutes ago.',
    severity: 'SEV3',
  })
  const path = `/api/v1/projects/${project.id}/incidents/${incident.id}`

  // The server refuses a cancellation without a reason and records nothing.
  expect((await bob.api.send('PATCH', `${path}/status`, { status: 'CANCELLED', version: 1 })).status()).toBe(400)

  await bob.page.goto(`/projects/${project.id}/incidents/${incident.id}`)
  const actions = bob.page.getByRole('group', { name: 'Incident actions' })
  await actions.getByRole('button', { name: 'Cancel Incident' }).click()
  const dialog = bob.page.getByRole('dialog')
  await dialog.getByLabel('Reason').fill('Duplicate of an earlier report')
  await dialog.getByRole('button', { name: 'Cancel Incident' }).click()
  await expect(bob.page.getByText('Changed status from Open to Cancelled')).toBeVisible()
  await expect(actions.getByRole('button')).toHaveCount(0)

  const stored = await alice.api.expect<Incident>(200, 'GET', path)
  expect(stored.status).toBe('CANCELLED')
  expect(stored.version).toBe(2)
  const reopen = await bob.api.send('PATCH', `${path}/status`, { status: 'INVESTIGATING', version: 2, reason: 'Try again' })
  expect(reopen.status()).toBe(409)
})
