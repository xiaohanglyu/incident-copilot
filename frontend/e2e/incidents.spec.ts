import { expect, test } from '@playwright/test'
import { MockBackend, project, user } from './mock-backend'
import { expectNoHorizontalScroll, inNavigation, press } from './viewport'

function setUp() {
  const owner = user('Bob Li')
  const onCall = user('Erin Park')
  const teammate = user('Dave Kim')
  const stakeholder = user('Sam Lee')
  const commerce = project('Commerce', 'admin')
  const backend = new MockBackend()
    .addUser(owner, onCall, teammate, stakeholder)
    .addProject(commerce, {
      [owner.id]: ['PROJECT_OWNER'],
      [onCall.id]: ['ON_CALL_ENGINEER'],
      [teammate.id]: ['ON_CALL_ENGINEER'],
      [stakeholder.id]: ['STAKEHOLDER'],
    })
  return { backend, owner, onCall, teammate, stakeholder, commerce }
}

test('an on-call engineer reports, finds and resolves an incident without a model', async ({ page }, testInfo) => {
  const { backend, onCall, commerce } = setUp()
  backend.signIn(onCall)
  await backend.install(page)
  await page.goto(`/projects/${commerce.id}`)

  await inNavigation(page, testInfo, (navigation) => press(navigation.getByRole('link', { name: 'Incidents' }), testInfo))
  await expect(page.getByText('No incidents yet')).toBeVisible()
  await press(page.getByRole('link', { name: 'New Incident' }), testInfo)
  await expect(page.getByRole('heading', { name: 'New Incident', level: 1 })).toBeVisible()

  // Missing fields are explained, and nothing typed is lost.
  await page.getByLabel('Title', { exact: true }).fill('Checkout returns 502')
  await press(page.getByRole('button', { name: 'Report incident' }), testInfo)
  await expect(page.getByLabel('Description')).toHaveAccessibleDescription('Describe what is happening.')
  await expect(page.getByLabel('Title', { exact: true })).toHaveValue('Checkout returns 502')
  await page.getByLabel('Severity').selectOption('SEV2')
  await page.getByLabel('Description').fill('Customers cannot pay.')
  await expectNoHorizontalScroll(page)
  await press(page.getByRole('button', { name: 'Report incident' }), testInfo)

  // The details page opens, with the actions in the header.
  await expect(page.getByRole('heading', { name: 'Checkout returns 502' })).toBeVisible()
  await expect(page.getByText('The investigation has not started.')).toBeVisible()
  const actions = page.getByRole('group', { name: 'Incident actions' })
  await expect(actions.getByRole('button')).toHaveText(['Edit', 'Start Investigation', 'Cancel Incident'])
  await expectNoHorizontalScroll(page)

  await press(actions.getByRole('button', { name: 'Start Investigation' }), testInfo)
  await press(page.getByRole('dialog').getByRole('button', { name: 'Start Investigation' }), testInfo)
  await expect(page.getByText('Changed status from Open to Investigating')).toBeVisible()

  await press(actions.getByRole('button', { name: 'Confirm Resolution' }), testInfo)
  await press(page.getByRole('dialog').getByRole('button', { name: 'Confirm Resolution' }), testInfo)
  await expect(page.getByText('Changed status from Investigating to Resolved')).toBeVisible()
  await expect(actions.getByRole('button', { name: 'Edit' })).toHaveCount(0)

  // Reopen needs a reason.
  await press(actions.getByRole('button', { name: 'Reopen' }), testInfo)
  const dialog = page.getByRole('dialog')
  await press(dialog.getByRole('button', { name: 'Reopen' }), testInfo)
  await expect(dialog.getByLabel('Reason')).toHaveAccessibleDescription('Say why the incident needs more work.')
  await dialog.getByLabel('Reason').fill('Errors are back')
  await press(dialog.getByRole('button', { name: 'Reopen' }), testInfo)
  await expect(page.getByText('Reason: Errors are back')).toBeVisible()

  // The list finds it by number and by title, and the filters combine.
  const number = backend.incidents[0]!.incidentNumber
  await expect(page.getByText(number, { exact: true })).toBeVisible()
  await page.goto(`/projects/${commerce.id}/incidents`)
  await page.getByLabel('Search by incident number or title').fill(number.toLowerCase())
  await press(page.getByRole('button', { name: 'Search' }), testInfo)
  await expect(page.getByRole('list', { name: 'Incidents' }).getByRole('listitem')).toHaveCount(1)
  await page.getByLabel('Status').selectOption('CLOSED')
  await expect(page.getByText('No incidents match')).toBeVisible()
  await press(page.getByRole('button', { name: 'Clear search and filters' }), testInfo)
  await expect(page.getByRole('list', { name: 'Incidents' }).getByText('Investigating')).toBeVisible()
  await expectNoHorizontalScroll(page)
})

test('a teammate reads an incident without actions and a stakeholder sees none', async ({ page }, testInfo) => {
  const { backend, onCall, teammate, stakeholder, commerce } = setUp()
  backend.signIn(onCall)
  await backend.install(page)
  await page.goto(`/projects/${commerce.id}/incidents/new`)
  await page.getByLabel('Title', { exact: true }).fill('Search is slow')
  await page.getByLabel('Severity').selectOption('SEV3')
  await page.getByLabel('Description').fill('p99 above 3s')
  await press(page.getByRole('button', { name: 'Report incident' }), testInfo)
  await expect(page.getByRole('heading', { name: 'Search is slow' })).toBeVisible()
  const incidentUrl = page.url()

  backend.signIn(teammate)
  await page.goto(incidentUrl)
  await expect(page.getByRole('heading', { name: 'Search is slow' })).toBeVisible()
  await expect(page.getByRole('group', { name: 'Incident actions' }).getByRole('button')).toHaveCount(0)
  await expect(page.getByText('Erin Park').first()).toBeVisible()

  backend.signIn(stakeholder)
  await page.goto(`/projects/${commerce.id}/incidents`)
  await expect(page.getByText('No incidents yet')).toBeVisible()
  await expect(page.getByRole('link', { name: 'New Incident' })).toHaveCount(0)
  await page.goto(incidentUrl)
  await expect(page.getByText("You don't have access to this page")).toBeVisible()
})

test('a stale edit offers a reload and keeps the newer change', async ({ page }, testInfo) => {
  const { backend, onCall, commerce } = setUp()
  backend.signIn(onCall)
  await backend.install(page)
  await page.goto(`/projects/${commerce.id}/incidents/new`)
  await page.getByLabel('Title', { exact: true }).fill('Checkout returns 502')
  await page.getByLabel('Severity').selectOption('SEV2')
  await page.getByLabel('Description').fill('Customers cannot pay.')
  await press(page.getByRole('button', { name: 'Report incident' }), testInfo)
  await expect(page.getByRole('heading', { name: 'Checkout returns 502' })).toBeVisible()

  await press(page.getByRole('button', { name: 'Edit' }), testInfo)
  // Someone else changes the incident while the form is open.
  const incident = backend.incidents[0]!
  Object.assign(incident, { title: 'Checkout returns 503', version: incident.version + 1 })

  const dialog = page.getByRole('dialog', { name: 'Edit details' })
  await dialog.getByLabel('Severity').selectOption('SEV1')
  await press(dialog.getByRole('button', { name: 'Save details' }), testInfo)
  await expect(dialog.getByText(/Someone else changed this incident/)).toBeVisible()
  await press(dialog.getByRole('button', { name: 'Reload incident' }), testInfo)
  await expect(page.getByRole('heading', { name: 'Checkout returns 503' })).toBeVisible()
  await expect(page.getByText('SEV2', { exact: false }).first()).toBeVisible()
})

test('an on-call engineer cancels a false alarm with a reason, which ends it', async ({ page }, testInfo) => {
  const { backend, onCall, commerce } = setUp()
  backend.signIn(onCall)
  await backend.install(page)
  await page.goto(`/projects/${commerce.id}/incidents/new`)
  await page.getByLabel('Title', { exact: true }).fill('Disk alert on a test host')
  await page.getByLabel('Severity').selectOption('SEV4')
  await page.getByLabel('Description').fill('A probe filled a scratch disk.')
  await press(page.getByRole('button', { name: 'Report incident' }), testInfo)
  await expect(page.getByRole('heading', { name: 'Disk alert on a test host' })).toBeVisible()

  const actions = page.getByRole('group', { name: 'Incident actions' })
  await press(actions.getByRole('button', { name: 'Cancel Incident' }), testInfo)
  const dialog = page.getByRole('dialog')
  await press(dialog.getByRole('button', { name: 'Cancel Incident' }), testInfo)
  await expect(dialog.getByLabel('Reason')).toHaveAccessibleDescription(/Say why the incident is cancelled/)
  await expectNoHorizontalScroll(page)
  await dialog.getByLabel('Reason').fill('False alarm: a test probe')
  await press(dialog.getByRole('button', { name: 'Cancel Incident' }), testInfo)

  await expect(page.getByText('Changed status from Open to Cancelled')).toBeVisible()
  await expect(page.getByText('Reason: False alarm: a test probe')).toBeVisible()
  await expect(actions.getByRole('button')).toHaveCount(0)
  expect(backend.incidents[0]!.status).toBe('CANCELLED')

  await page.goto(`/projects/${commerce.id}/incidents`)
  await page.getByLabel('Status').selectOption('CANCELLED')
  await expect(page.getByRole('list', { name: 'Incidents' }).getByText('Cancelled')).toBeVisible()
})
