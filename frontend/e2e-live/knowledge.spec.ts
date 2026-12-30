import { createProject, expect, inNavigation, test, uniqueName } from './fixtures'

type Entity = { id: string; revision: number }

const denied = "You don't have access to this page"

test('owners write and publish a document that an engineer reads', async ({ signInAs, restore }, testInfo) => {
  const alice = await signInAs('alice')
  const bob = await signInAs('bob')
  const carol = await signInAs('carol')
  const project = await createProject(alice, restore, uniqueName('Knowledge', testInfo), [bob])
  await bob.api.expect(201, 'POST', `/api/v1/projects/${project.id}/members`, { userId: carol.id, roles: ['ON_CALL_ENGINEER'] })
  const documentsPath = `/api/v1/projects/${project.id}/documents`

  // Bob creates a base and a draft in the UI.
  await bob.page.goto(`/projects/${project.id}`)
  await inNavigation(bob.page, testInfo, (navigation) => navigation.getByRole('link', { name: 'Knowledge' }).click())
  await bob.page.getByRole('button', { name: 'New Knowledge Base' }).click()
  await bob.page.getByLabel('Name').fill('Operations')
  await bob.page.getByRole('button', { name: 'Save' }).click()
  await expect(bob.page.getByRole('heading', { name: 'Operations' })).toBeVisible()
  await bob.page.getByRole('link', { name: 'New Document' }).click()
  await bob.page.getByLabel('Title').fill('Database failover')
  await bob.page.getByLabel('Markdown').fill('# Steps\n\n<script>window.hacked = true</script>')
  const created = bob.page.waitForResponse(
    (response) => response.url().endsWith(documentsPath) && response.request().method() === 'POST',
  )
  await bob.page.getByRole('button', { name: 'Save draft' }).click()
  const document = (await (await created).json()) as Entity
  await expect(bob.page.getByRole('heading', { name: 'Database failover' })).toBeVisible()

  // Alice, an admin, opens the same draft: the script stays text. She saves before Bob does.
  await alice.page.goto(`/projects/${project.id}/knowledge/documents/${document.id}`)
  const preview = alice.page.getByRole('region', { name: 'Preview' })
  await expect(preview).toContainText('<script>window.hacked = true</script>')
  expect(await alice.page.evaluate(() => 'hacked' in window)).toBe(false)
  await bob.page.getByLabel('Markdown').fill("Bob's steps")
  await alice.page.getByLabel('Markdown').fill("Alice's steps")
  await alice.page.getByRole('button', { name: 'Save draft' }).click()
  await expect(alice.page.getByRole('status').filter({ hasText: 'Saved by Alice Chen' })).toBeVisible()

  // Bob's save is refused and his text stays until he reloads.
  await bob.page.getByRole('button', { name: 'Save draft' }).click()
  await expect(bob.page.getByRole('button', { name: 'Discard my edits and reload' })).toBeVisible()
  await expect(bob.page.getByLabel('Markdown')).toHaveValue("Bob's steps")
  await bob.page.getByRole('button', { name: 'Discard my edits and reload' }).click()
  await expect(bob.page.getByLabel('Markdown')).toHaveValue("Alice's steps")

  // Carol, on call, finds nothing until Bob publishes, and never the draft.
  const documentPage = `/projects/${project.id}/knowledge/documents/${document.id}`
  await carol.page.goto(documentPage)
  await expect(carol.page.getByText('Document not found')).toBeVisible()
  await carol.page.goto(`${documentPage}/edit`)
  await expect(carol.page.getByText(denied)).toBeVisible()
  expect((await carol.api.send('GET', `${documentsPath}/${document.id}/draft`)).status()).toBe(403)

  await bob.page.getByRole('button', { name: 'Publish' }).click()
  await expect(bob.page.getByRole('article')).toContainText("Alice's steps")
  await carol.page.goto(documentPage)
  await expect(carol.page.getByRole('article')).toContainText("Alice's steps")

  // Bob's next draft stays private; after its publication he rolls back to the first version.
  await bob.page.getByRole('link', { name: 'Edit', exact: true }).click()
  await bob.page.getByLabel('Markdown').fill('Second steps')
  await bob.page.getByRole('button', { name: 'Save draft' }).click()
  await expect(bob.page.getByText('Unpublished changes')).toBeVisible()
  await carol.page.reload()
  await expect(carol.page.getByRole('article')).toContainText("Alice's steps")
  await bob.page.getByRole('button', { name: 'Publish' }).click()
  await expect(bob.page.getByRole('article')).toContainText('Second steps')
  await bob.page.getByRole('link', { name: 'v1 · Database failover' }).click()
  await bob.page.getByRole('button', { name: 'Roll back to this version' }).click()
  await bob.page.getByRole('dialog').getByRole('button', { name: 'Roll back' }).click()
  await expect(bob.page.getByRole('article')).toContainText("Alice's steps")
  await carol.page.reload()
  await expect(carol.page.getByRole('article')).toContainText("Alice's steps")
  await expect(carol.page.getByRole('region', { name: 'Version history' }).getByRole('listitem')).toHaveCount(3)

  // Deleting the base takes the document with it.
  await bob.page.getByRole('main').getByRole('link', { name: 'Knowledge' }).click()
  await bob.page.getByRole('group', { name: 'Knowledge base actions' }).getByRole('button', { name: 'Delete' }).click()
  await expect(bob.page.getByRole('dialog')).toContainText('1 document will be deleted.')
  await bob.page.getByRole('dialog').getByRole('button', { name: 'Delete' }).click()
  await expect(bob.page.getByText('No knowledge bases yet')).toBeVisible()
  expect((await alice.api.send('GET', `${documentsPath}/${document.id}`)).status()).toBe(404)
})
