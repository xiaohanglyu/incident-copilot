import { expect, test } from '@playwright/test'
import { MockBackend, project, user } from './mock-backend'
import { expectNoHorizontalScroll, inNavigation, press } from './viewport'

function setUp() {
  const owner = user('Bob Li')
  const onCall = user('Erin Park')
  const commerce = project('Commerce', 'admin')
  const backend = new MockBackend()
    .addUser(owner, onCall)
    .addProject(commerce, { [owner.id]: ['PROJECT_OWNER'], [onCall.id]: ['ON_CALL_ENGINEER'] })
  return { backend, owner, onCall, commerce }
}

test('an owner writes, moves and deletes a document', async ({ page }, testInfo) => {
  const { backend, owner, commerce } = setUp()
  backend.signIn(owner)
  await backend.install(page)
  await page.goto(`/projects/${commerce.id}`)

  await inNavigation(page, testInfo, (navigation) => press(navigation.getByRole('link', { name: 'Knowledge' }), testInfo))
  await expect(page.getByText('No knowledge bases yet')).toBeVisible()
  for (const name of ['Archive', 'Operations']) {
    await press(page.getByRole('button', { name: 'New Knowledge Base' }), testInfo)
    await page.getByLabel('Name').fill(name)
    await press(page.getByRole('button', { name: 'Save' }), testInfo)
    await expect(page.getByRole('heading', { name })).toBeVisible()
  }

  // The new document starts in the base it was opened from, and the preview runs no script.
  await press(page.getByRole('link', { name: 'New Document' }), testInfo)
  await expect(page.getByLabel('Knowledge base', { exact: true })).toHaveValue(backend.knowledgeBases[1]!.id)
  await page.getByLabel('Title').fill('Database failover')
  await page
    .getByLabel('Markdown')
    .fill(`# Steps\n\n<script>window.hacked = true</script><img src=x onerror="window.hacked = true">\n\n| ${'wide | '.repeat(30)}\n|${'---|'.repeat(30)}`)
  const preview = page.getByRole('region', { name: 'Preview' })
  await expect(preview.getByRole('heading', { name: 'Steps' })).toBeVisible()
  await expect(preview).toContainText('<script>window.hacked = true</script>')
  await expect(preview.locator('script, img')).toHaveCount(0)
  expect(await page.evaluate(() => 'hacked' in window)).toBe(false)
  await expectNoHorizontalScroll(page)
  await press(page.getByRole('button', { name: 'Save draft' }), testInfo)
  await expect(page.getByRole('heading', { name: 'Database failover' })).toBeVisible()
  await expectNoHorizontalScroll(page)

  await page.getByLabel('Knowledge base', { exact: true }).selectOption({ label: 'Archive' })
  await press(page.getByRole('button', { name: 'Move' }), testInfo)
  await expect(page.getByText('Document moved')).toBeVisible()

  // Deleting the base shows what goes with it first.
  await press(page.getByRole('main').getByRole('link', { name: 'Knowledge' }), testInfo)
  await expect(page.getByRole('link', { name: 'Database failover' })).toBeVisible()
  await expectNoHorizontalScroll(page)
  await press(page.getByRole('group', { name: 'Knowledge base actions' }).getByRole('button', { name: 'Delete' }), testInfo)
  const dialog = page.getByRole('dialog')
  await expect(dialog).toContainText('1 document will be deleted.')
  await press(dialog.getByRole('button', { name: 'Delete' }), testInfo)
  await expect(page.getByText('No documents yet')).toBeVisible()
  await expect(page.getByRole('navigation', { name: 'Knowledge bases' }).getByRole('link')).toHaveText(['All Documents', /^Operations/])
})

test('unsaved edits survive a conflict and are not lost by leaving', async ({ page }, testInfo) => {
  const { backend, owner, commerce } = setUp()
  backend.knowledgeBases.push({ id: 'base-1', projectId: commerce.id, name: 'Operations', description: null, enabled: true, revision: 1 })
  backend.documents.push({
    id: 'document-1',
    projectId: commerce.id,
    knowledgeBaseId: 'base-1',
    enabled: true,
    revision: 1,
    draft: { title: 'Failover', description: null, type: 'RUNBOOK', tags: [], body: 'Old', revision: 1, updatedBy: owner.id, updatedAt: '2026-12-16T09:00:00Z' },
  })
  backend.signIn(owner)
  await backend.install(page)
  await page.goto(`/projects/${commerce.id}/knowledge/documents/document-1`)
  const body = page.getByLabel('Markdown')
  await body.fill('Mine')

  // Someone else saves first.
  Object.assign(backend.documents[0]!.draft, { body: 'Theirs', revision: 2 })
  await press(page.getByRole('button', { name: 'Save draft' }), testInfo)
  await expect(page.getByRole('alert')).toContainText('Someone else saved this draft.')
  await expect(body).toHaveValue('Mine')

  await press(page.getByRole('main').getByRole('link', { name: 'Knowledge' }), testInfo)
  await press(page.getByRole('dialog').getByRole('button', { name: 'Keep editing' }), testInfo)
  await expect(body).toHaveValue('Mine')

  await press(page.getByRole('button', { name: 'Discard my edits and reload' }), testInfo)
  await expect(body).toHaveValue('Theirs')
  await press(page.getByRole('main').getByRole('link', { name: 'Knowledge' }), testInfo)
  await expect(page.getByRole('heading', { name: 'Operations' })).toBeVisible()
})

test('an on-call engineer has no Knowledge page before anything is published', async ({ page }, testInfo) => {
  const { backend, onCall, commerce } = setUp()
  backend.signIn(onCall)
  await backend.install(page)
  await page.goto(`/projects/${commerce.id}/knowledge`)

  await expect(page.getByText("You don't have access to this page")).toBeVisible()
  await inNavigation(page, testInfo, async (navigation) => {
    await expect(navigation.getByRole('link', { name: 'Incidents' })).toBeVisible()
    await expect(navigation.getByRole('link', { name: 'Knowledge' })).toHaveCount(0)
  })
})
