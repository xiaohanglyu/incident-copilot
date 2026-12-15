import { createProject, expect, expectNoGrants, memberRoles, test, uniqueName, type Actor } from './fixtures'

const denied = "You don't have access to this page"

/** Removes Carol from the project if a test left her there, then checks she has no grants. */
function restoreCarol(restore: (step: () => Promise<unknown>) => void, alice: Actor, carol: Actor, projectId: string) {
  restore(async () => {
    const response = await alice.api.send('DELETE', `/api/v1/projects/${projectId}/members/${carol.id}`)
    expect([204, 404], 'remove Carol').toContain(response.status())
    await expectNoGrants(carol)
  })
}

test('an owner adds, edits and removes a member, and the member’s access follows', async ({ signInAs, restore }, testInfo) => {
  const carol = await signInAs('carol')
  const bob = await signInAs('bob')
  const alice = await signInAs('alice')
  await expectNoGrants(carol)
  const project = await createProject(alice, restore, uniqueName('Members', testInfo), [bob])
  restoreCarol(restore, alice, carol, project.id)
  const { page } = bob
  const carolRow = page.getByRole('table', { name: 'Members' }).getByRole('row').filter({ hasText: carol.account.name })
  const field = page.getByLabel('Email or user ID')

  // Add Carol by email as a stakeholder.
  await page.goto(`/projects/${project.id}/members`)
  await field.fill(carol.account.email.toUpperCase())
  await page.getByRole('checkbox', { name: /^Stakeholder/ }).check()
  await page.getByRole('button', { name: 'Add member' }).click()
  await expect(carolRow).toContainText('Stakeholder')
  expect(await memberRoles(bob, project.id, carol.id)).toEqual(['STAKEHOLDER'])

  await carol.page.goto(`/projects/${project.id}`)
  await expect(carol.page.getByRole('heading', { name: project.name })).toBeVisible()

  // A second add with another role is refused and keeps her role.
  await field.fill(carol.account.email)
  await page.getByRole('checkbox', { name: /^Stakeholder/ }).uncheck()
  await page.getByRole('checkbox', { name: /^On-call engineer/ }).check()
  const duplicate = page.waitForResponse((response) => response.url().endsWith(`/projects/${project.id}/members`) && response.request().method() === 'POST')
  await page.getByRole('button', { name: 'Add member' }).click()
  const refused = await duplicate
  expect(refused.status()).toBe(409)
  expect(((await refused.json()) as { code: string }).code).toBe('ALREADY_PROJECT_MEMBER')
  await expect(page.getByText(/already a member/)).toBeVisible()
  await page.reload()
  await expect(carolRow).toContainText('Stakeholder')
  await expect(carolRow).not.toContainText('On-call engineer')
  expect(await memberRoles(bob, project.id, carol.id)).toEqual(['STAKEHOLDER'])

  // Change her role.
  await page.getByRole('button', { name: `Edit roles of ${carol.account.name}` }).click()
  const dialog = page.getByRole('dialog', { name: 'Edit roles' })
  await dialog.getByRole('checkbox', { name: /^Stakeholder/ }).uncheck()
  await dialog.getByRole('checkbox', { name: /^On-call engineer/ }).check()
  await dialog.getByRole('button', { name: 'Save roles' }).click()
  await expect(dialog).toBeHidden()
  await page.reload()
  await expect(carolRow).toContainText('On-call engineer')
  await expect(carolRow).not.toContainText('Stakeholder')
  expect(await memberRoles(bob, project.id, carol.id)).toEqual(['ON_CALL_ENGINEER'])

  // Remove her; she loses the project.
  await page.getByRole('button', { name: `Remove ${carol.account.name}` }).click()
  const confirm = page.getByRole('dialog', { name: 'Remove this member?' })
  await confirm.getByRole('button', { name: 'Remove', exact: true }).click()
  await expect(confirm).toBeHidden()
  await expect(carolRow).toHaveCount(0)
  expect(await memberRoles(bob, project.id, carol.id)).toBeUndefined()

  await carol.page.reload()
  await expect(carol.page.getByText(denied)).toBeVisible()
  await expect(carol.page.getByRole('heading', { name: project.name })).toHaveCount(0)
  await expectNoGrants(carol)
})

test('the only active owner stays when an admin tries to remove them', async ({ signInAs, restore }, testInfo) => {
  const bob = await signInAs('bob')
  const alice = await signInAs('alice')
  const project = await createProject(alice, restore, uniqueName('Last owner', testInfo), [bob])
  const { page } = alice
  const bobRow = page.getByRole('table', { name: 'Members' }).getByRole('row').filter({ hasText: bob.account.name })

  await page.goto(`/projects/${project.id}/members`)
  await page.getByRole('button', { name: `Remove ${bob.account.name}` }).click()
  const confirm = page.getByRole('dialog', { name: 'Remove this member?' })
  const removal = page.waitForResponse((response) => response.url().endsWith(`/members/${bob.id}`) && response.request().method() === 'DELETE')
  await confirm.getByRole('button', { name: 'Remove', exact: true }).click()
  const refused = await removal
  expect(refused.status()).toBe(409)
  expect(((await refused.json()) as { code: string }).code).toBe('LAST_ACTIVE_PROJECT_OWNER')
  await expect(confirm.getByRole('alert')).toContainText('at least one active owner')

  await page.reload()
  await expect(bobRow).toContainText('Owner')
  expect(await memberRoles(alice, project.id, bob.id)).toEqual(['PROJECT_OWNER'])
})
