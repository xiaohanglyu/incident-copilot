import { createProject, expect, test, uniqueName } from './fixtures'

const denied = "You don't have access to this page"

test('an owner edits a project the admin created for them, and the admin sees the change', async ({ signInAs, restore }, testInfo) => {
  const bob = await signInAs('bob')
  const alice = await signInAs('alice')
  const name = uniqueName('Lifecycle', testInfo)

  // Alice creates the project in the UI, with Bob as its initial owner.
  await alice.page.goto('/admin/projects')
  await alice.page.getByRole('button', { name: 'Create project' }).click()
  const create = alice.page.getByRole('dialog', { name: 'Create a project' })
  await create.getByLabel('Project name').fill(name)
  await create.getByLabel('Find an owner by email or user ID').fill(bob.account.email)
  await create.getByRole('button', { name: 'Find' }).click()
  await create.getByRole('button', { name: 'Add as owner' }).click()
  await expect(create.getByRole('list', { name: 'Initial owners' })).toContainText(bob.account.name)
  const created = alice.page.waitForResponse((response) => response.url().endsWith('/api/v1/projects') && response.request().method() === 'POST')
  await create.getByRole('button', { name: 'Create', exact: true }).click()
  const project = (await (await created).json()) as { id: string }
  restore(() => alice.api.send('PATCH', `/api/v1/projects/${project.id}/status`, { status: 'DISABLED' }))
  await expect(create).toBeHidden()

  // Bob finds it after a reload and edits its description.
  await bob.page.reload()
  await bob.page.getByRole('main').getByRole('link', { name: new RegExp(name) }).click()
  await expect(bob.page.getByRole('heading', { name })).toBeVisible()
  await bob.page.getByRole('button', { name: 'Edit details' }).click()
  const edit = bob.page.getByRole('dialog', { name: 'Edit project details' })
  await edit.getByLabel('Description').fill(`Edited by Bob on ${testInfo.project.name}`)
  await edit.getByRole('button', { name: 'Save' }).click()
  await expect(edit).toBeHidden()

  // Alice sees Bob's change after a reload.
  await alice.page.reload()
  await expect(
    alice.page.getByRole('table', { name: 'Projects' }).getByRole('row').filter({ hasText: name }),
  ).toContainText(`Edited by Bob on ${testInfo.project.name}`)
})

test('a stakeholder sees no management controls and the server refuses protected data', async ({ signInAs, restore }, testInfo) => {
  const bob = await signInAs('bob')
  const dave = await signInAs('dave')
  const alice = await signInAs('alice')
  const owned = await createProject(alice, restore, uniqueName('Owned', testInfo), [bob])
  const viewed = await createProject(alice, restore, uniqueName('Viewed', testInfo), [dave])
  await alice.api.expect(201, 'POST', `/api/v1/projects/${viewed.id}/members`, { userId: bob.id, roles: ['STAKEHOLDER'] })
  const { page } = bob

  await page.goto(`/projects/${owned.id}`)
  await expect(page.getByRole('heading', { name: owned.name })).toBeVisible()
  await expect(page.getByRole('button', { name: 'Edit details' })).toBeVisible()
  await expect(page.getByRole('link', { name: 'Manage members' })).toBeVisible()

  // Switch through the project switcher: on phones it is in the drawer.
  if (testInfo.project.use.isMobile) {
    await page.getByRole('button', { name: 'Open navigation' }).tap()
    await page.getByRole('dialog', { name: 'Navigation' }).getByLabel('Current project').selectOption(viewed.id)
  } else {
    await page.locator('aside').getByLabel('Current project').selectOption(viewed.id)
  }
  await expect(page).toHaveURL(`/projects/${viewed.id}`)
  await expect(page.getByRole('heading', { name: viewed.name })).toBeVisible()
  await expect(page.getByRole('heading', { name: owned.name })).toHaveCount(0)
  await expect(page.getByRole('button', { name: 'Edit details' })).toHaveCount(0)
  await expect(page.getByRole('link', { name: 'Manage members' })).toHaveCount(0)

  // Typing restricted URLs shows a denial and no data.
  await page.goto(`/projects/${viewed.id}/members`)
  await expect(page.getByText(denied)).toBeVisible()
  await expect(page.getByRole('table')).toHaveCount(0)
  await expect(page.getByText(dave.account.name)).toHaveCount(0)
  await page.goto('/admin/users')
  await expect(page.getByText(denied)).toBeVisible()
  await expect(page.getByRole('table')).toHaveCount(0)

  // The server refuses the same data, and the session survives.
  expect((await bob.api.send('GET', `/api/v1/projects/${viewed.id}/members?page=0&size=10`)).status()).toBe(403)
  expect((await bob.api.send('GET', '/api/v1/users?page=0&size=10')).status()).toBe(403)
  await bob.api.expect(200, 'GET', '/api/v1/me')
  await page.goto('/')
  await expect(page.getByRole('heading', { name: 'Welcome, Bob Li' })).toBeVisible()
})

test('disabling a project revokes its owner’s access until it is reactivated', async ({ signInAs, restore }, testInfo) => {
  const bob = await signInAs('bob')
  const alice = await signInAs('alice')
  const project = await createProject(alice, restore, uniqueName('Paused', testInfo), [bob])
  const membersPath = `/api/v1/projects/${project.id}/members?page=0&size=10`
  await bob.page.goto(`/projects/${project.id}`)
  await expect(bob.page.getByRole('button', { name: 'Edit details' })).toBeVisible()

  await alice.page.goto('/admin/projects')
  const row = alice.page.getByRole('table', { name: 'Projects' }).getByRole('row').filter({ hasText: project.name })
  await row.getByRole('button', { name: `Disable ${project.name}` }).click()
  await alice.page.getByRole('dialog').getByRole('button', { name: 'Disable', exact: true }).click()
  await expect(row).toContainText('Disabled')

  await bob.page.reload()
  await expect(bob.page.getByText(denied)).toBeVisible()
  await expect(bob.page.getByRole('heading', { name: project.name })).toHaveCount(0)
  expect((await bob.api.send('GET', membersPath)).status()).toBe(403)

  await row.getByRole('button', { name: `Reactivate ${project.name}` }).click()
  await alice.page.getByRole('dialog').getByRole('button', { name: 'Reactivate', exact: true }).click()
  await expect(row).toContainText('Active')

  await bob.page.reload()
  await expect(bob.page.getByRole('heading', { name: project.name })).toBeVisible()
  await expect(bob.page.getByRole('button', { name: 'Edit details' })).toBeVisible()
  await bob.api.expect(200, 'GET', membersPath)
})
