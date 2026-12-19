import { expect, test, type Page } from '@playwright/test'
import { MockBackend, project, user } from './mock-backend'
import { expectNoHorizontalScroll, press } from './viewport'

function setUp() {
  const bob = user('Bob Li')
  const dave = user('Dave Kim')
  const erin = user('Erin Park')
  const activeTwin = user('Sam Active', { email: 'sam@example.com' })
  const disabledTwin = user('Sam Disabled', { email: 'SAM@example.com', status: 'DISABLED' })
  const commerce = project('Commerce', 'admin')
  const backend = new MockBackend()
    .addUser(bob, dave, erin, activeTwin, disabledTwin)
    .addProject(commerce, { [bob.id]: ['PROJECT_OWNER'], [dave.id]: ['STAKEHOLDER'] })
  backend.signIn(bob)
  return { backend, bob, dave, erin, activeTwin, disabledTwin, commerce }
}

const row = (page: Page, name: string) => page.getByRole('table', { name: 'Members' }).getByRole('row').filter({ hasText: name })

test('an owner adds, edits and removes members on every viewport', async ({ page }, testInfo) => {
  const { backend, erin, dave, activeTwin, disabledTwin, commerce } = setUp()
  await backend.install(page)
  await page.goto(`/projects/${commerce.id}/members`)
  await expect(page.getByRole('table', { name: 'Members' })).toBeVisible()
  const field = page.getByLabel('Email or user ID')
  const add = page.getByRole('button', { name: 'Add member' })

  // By email, ignoring case and spaces.
  await field.fill('  ERIN.PARK@example.com ')
  await page.getByRole('checkbox', { name: /^On-call engineer/ }).check()
  await press(add, testInfo)
  await expect(row(page, 'Erin Park')).toContainText('On-call engineer')

  // A duplicate add keeps the original roles.
  await field.fill(erin.email!)
  await page.getByRole('checkbox', { name: /^Owner/ }).check()
  await press(add, testInfo)
  await expect(page.getByText(/already a member/)).toBeVisible()
  await expect(row(page, 'Erin Park')).toContainText('On-call engineer')
  await expect(row(page, 'Erin Park')).not.toContainText('Owner')
  expect(backend.rolesOf(commerce.id, erin.id)).toEqual(['ON_CALL_ENGINEER'])
  await page.getByRole('checkbox', { name: /^Owner/ }).uncheck()

  // An ambiguous email keeps the roles and asks for the user ID.
  await field.fill('sam@example.com')
  await page.getByRole('checkbox', { name: /^Stakeholder/ }).check()
  await press(add, testInfo)
  await expect(field).toHaveAccessibleDescription(/Several accounts use this email/)
  await expect(page.getByRole('checkbox', { name: /^Stakeholder/ })).toBeChecked()
  await field.fill(activeTwin.id)
  await press(add, testInfo)
  await expect(row(page, 'Sam Active')).toContainText('Stakeholder')
  expect(backend.rolesOf(commerce.id, disabledTwin.id)).toEqual([])

  // Edit roles: appoint another owner.
  await press(page.getByRole('button', { name: 'Edit roles of Dave Kim' }), testInfo)
  const dialog = page.getByRole('dialog', { name: 'Edit roles' })
  await dialog.getByRole('checkbox', { name: /^Owner/ }).check()
  await press(dialog.getByRole('button', { name: 'Save roles' }), testInfo)
  await expect(dialog).toBeHidden()
  await expect(row(page, 'Dave Kim')).toContainText('Owner')
  expect(backend.rolesOf(commerce.id, dave.id)).toEqual(['PROJECT_OWNER', 'STAKEHOLDER'])

  // Remove.
  await press(page.getByRole('button', { name: 'Remove Erin Park' }), testInfo)
  const confirm = page.getByRole('dialog', { name: 'Remove this member?' })
  await press(confirm.getByRole('button', { name: 'Remove', exact: true }), testInfo)
  await expect(confirm).toBeHidden()
  await expect(row(page, 'Erin Park')).toHaveCount(0)
  await expectNoHorizontalScroll(page)
})

test('the last active owner cannot be removed', async ({ page }, testInfo) => {
  const { backend, bob, commerce } = setUp()
  const alice = user('Alice Chen', { globalRoles: ['ADMIN'] })
  backend.addUser(alice)
  backend.signIn(alice)
  await backend.install(page)
  await page.goto(`/projects/${commerce.id}/members`)

  await press(page.getByRole('button', { name: 'Remove Bob Li' }), testInfo)
  const confirm = page.getByRole('dialog', { name: 'Remove this member?' })
  await press(confirm.getByRole('button', { name: 'Remove', exact: true }), testInfo)

  await expect(confirm.getByRole('alert')).toContainText('at least one active owner')
  expect(backend.rolesOf(commerce.id, bob.id)).toEqual(['PROJECT_OWNER'])
})

test('nobody can change their own membership', async ({ page }) => {
  const { backend, commerce } = setUp()
  await backend.install(page)
  await page.goto(`/projects/${commerce.id}/members`)

  await expect(row(page, 'Bob Li')).toContainText('You cannot change your own roles')
  await expect(page.getByRole('button', { name: 'Edit roles of Bob Li' })).toHaveCount(0)
})
