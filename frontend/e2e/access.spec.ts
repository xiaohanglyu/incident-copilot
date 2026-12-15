import { expect, test } from '@playwright/test'
import { MockBackend, project, user } from './mock-backend'
import { inNavigation, isPhone, press } from './viewport'

const denied = "You don't have access to this page"

test('switching from owner to stakeholder removes controls and the previous project’s data', async ({ page }, testInfo) => {
  const frank = user('Frank Ode')
  const commerce = project('Commerce', 'admin')
  const billing = project('Billing', 'admin')
  const backend = new MockBackend()
    .addUser(frank)
    .addProject(commerce, { [frank.id]: ['PROJECT_OWNER'] })
    .addProject(billing, { [frank.id]: ['STAKEHOLDER'] })
  backend.signIn(frank)
  await backend.install(page)

  await page.goto(`/projects/${commerce.id}`)
  await expect(page.getByRole('heading', { name: 'Commerce' })).toBeVisible()
  await expect(page.getByRole('button', { name: 'Edit details' })).toBeVisible()
  await inNavigation(page, testInfo, async (navigation) => {
    await expect(navigation.getByRole('link', { name: 'Members' })).toBeVisible()
    await navigation.getByLabel('Current project').selectOption(billing.id)
  })

  await expect(page).toHaveURL(`/projects/${billing.id}`)
  await expect(page.getByRole('heading', { name: 'Billing' })).toBeVisible()
  await expect(page.getByText('Commerce services')).toHaveCount(0)
  await expect(page.getByRole('button', { name: 'Edit details' })).toHaveCount(0)
  await expect(page.getByRole('link', { name: 'Manage members' })).toHaveCount(0)
  await inNavigation(page, testInfo, async (navigation) => {
    await expect(navigation.getByRole('link', { name: 'Overview' })).toBeVisible()
    await expect(navigation.getByRole('link', { name: 'Members' })).toHaveCount(0)
    if (isPhone(testInfo)) await page.keyboard.press('Escape')
  })

  await page.goto(`/projects/${billing.id}/members`)
  await expect(page.getByText(denied)).toBeVisible()
  await expect(page.getByRole('table', { name: 'Members' })).toHaveCount(0)
})

test('owners cannot open admin screens', async ({ page }) => {
  const frank = user('Frank Ode')
  const backend = new MockBackend().addUser(frank).addProject(project('Commerce', 'admin'), { [frank.id]: ['PROJECT_OWNER'] })
  backend.signIn(frank)
  await backend.install(page)

  for (const path of ['/admin/users', '/admin/projects']) {
    await page.goto(path)
    await expect(page.getByText(denied)).toBeVisible()
  }
  await expect(page.getByRole('navigation', { name: 'Administration' })).toHaveCount(0)
})

test('an admin manages users', async ({ page }, testInfo) => {
  const alice = user('Alice Chen', { globalRoles: ['ADMIN'] })
  const dave = user('Dave Kim')
  const backend = new MockBackend().addUser(alice, dave)
  backend.signIn(alice)
  await backend.install(page)

  await page.goto('/admin/users')
  await page.getByLabel('Email').fill('DAVE.KIM@example.com')
  await press(page.getByRole('button', { name: 'Apply' }), testInfo)
  await expect(page).toHaveURL(/email=DAVE.KIM/)
  const table = page.getByRole('table', { name: 'Users' })
  await expect(table.getByRole('row')).toHaveCount(2)
  await press(table.getByRole('link', { name: 'Dave Kim' }), testInfo)

  await expect(page.getByRole('heading', { name: 'Dave Kim' })).toBeVisible()
  await page.getByRole('checkbox', { name: /^Admin/ }).check()
  await press(page.getByRole('button', { name: 'Save roles' }), testInfo)
  await expect(page.getByText('Global roles saved')).toBeVisible()
  expect(dave.globalRoles).toEqual(['ADMIN'])

  await press(page.getByRole('button', { name: 'Disable account' }), testInfo)
  await press(page.getByRole('dialog').getByRole('button', { name: 'Disable', exact: true }), testInfo)
  await expect(page.getByRole('button', { name: 'Enable account' })).toBeVisible()
  expect(dave.status).toBe('DISABLED')

  await page.goto(`/admin/users/${alice.id}`)
  await expect(page.getByText('You cannot change your own roles or status')).toBeVisible()
  await expect(page.getByRole('button', { name: 'Disable account' })).toHaveCount(0)
})

test('an admin creates, edits, disables and reactivates projects', async ({ page }, testInfo) => {
  const alice = user('Alice Chen', { globalRoles: ['ADMIN'] })
  const dave = user('Dave Kim')
  const backend = new MockBackend().addUser(alice, dave)
  backend.signIn(alice)
  await backend.install(page)
  await page.goto('/admin/projects')

  await press(page.getByRole('button', { name: 'Create project' }), testInfo)
  const dialog = page.getByRole('dialog', { name: 'Create a project' })
  await press(dialog.getByRole('button', { name: 'Create', exact: true }), testInfo)
  await expect(dialog.getByText('Enter a project name.')).toBeVisible()
  await expect(dialog.getByText('Choose at least one active owner.')).toBeVisible()
  await dialog.getByLabel('Project name').fill('Payments')
  await dialog.getByLabel('Find an owner by email or user ID').fill('dave.kim@example.com')
  await press(dialog.getByRole('button', { name: 'Find' }), testInfo)
  await press(dialog.getByRole('button', { name: 'Add as owner' }), testInfo)
  await expect(dialog.getByRole('list', { name: 'Initial owners' })).toContainText('Dave Kim')
  await press(dialog.getByRole('button', { name: 'Create', exact: true }), testInfo)
  await expect(dialog).toBeHidden()

  const created = backend.projects.find((candidate) => candidate.name === 'Payments')!
  expect(backend.rolesOf(created.id, dave.id)).toEqual(['PROJECT_OWNER'])
  const table = page.getByRole('table', { name: 'Projects' })
  const projectRow = table.getByRole('row').filter({ hasText: 'Payments' })
  await expect(projectRow).toContainText('Active')

  await press(projectRow.getByRole('button', { name: 'Edit' }), testInfo)
  const edit = page.getByRole('dialog', { name: 'Edit project details' })
  await edit.getByLabel('Description').fill('Card and wallet payments')
  await press(edit.getByRole('button', { name: 'Save' }), testInfo)
  await expect(edit).toBeHidden()
  await expect(projectRow).toContainText('Card and wallet payments')

  await press(projectRow.getByRole('button', { name: 'Disable Payments' }), testInfo)
  await press(page.getByRole('dialog').getByRole('button', { name: 'Disable', exact: true }), testInfo)
  await expect(projectRow).toContainText('Disabled')
  await press(projectRow.getByRole('button', { name: 'Reactivate Payments' }), testInfo)
  await press(page.getByRole('dialog').getByRole('button', { name: 'Reactivate', exact: true }), testInfo)
  await expect(projectRow).toContainText('Active')
})
