import { expect, test } from '@playwright/test'
import { MockBackend, project, user, type MockModel } from './mock-backend'
import { expectNoHorizontalScroll, press } from './viewport'

function setUp() {
  const owner = user('Bob Li')
  const onCall = user('Erin Park')
  const commerce = project('Commerce', 'admin')
  const backend = new MockBackend()
    .addUser(owner, onCall)
    .addProject(commerce, { [owner.id]: ['PROJECT_OWNER'], [onCall.id]: ['ON_CALL_ENGINEER'] })
  backend.modelProviders.push({ id: 'local', name: 'Local', type: 'OPENAI_COMPATIBLE', enabled: true, credentialStatus: 'NOT_REQUIRED' })
  const model = (id: string, displayName: string): MockModel => ({
    id,
    providerId: 'local',
    name: id,
    displayName,
    contextWindow: 8192,
    maxOutputTokens: 1024,
    tokenizer: 't',
    enabled: true,
  })
  backend.models.push(model('local-gemma', 'Gemma'), model('local-qwen', 'Qwen'))
  return { backend, owner, onCall, commerce }
}

async function reportIncident(page: import('@playwright/test').Page, projectId: string, testInfo: import('@playwright/test').TestInfo) {
  await page.goto(`/projects/${projectId}/incidents/new`)
  await page.getByLabel('Title', { exact: true }).fill('Checkout requests time out')
  await page.getByLabel('Severity').selectOption('SEV2')
  await page.getByLabel('Description').fill('Customers cannot pay.')
  await press(page.getByRole('button', { name: 'Report incident' }), testInfo)
  await expect(page.getByRole('heading', { name: 'Checkout requests time out' })).toBeVisible()
}

test('the investigator starts the investigation by sending the first message, then follows up', async ({ page }, testInfo) => {
  const { backend, onCall, commerce } = setUp()
  backend.signIn(onCall)
  await backend.install(page)
  await reportIncident(page, commerce.id, testInfo)

  const workspace = page.getByRole('region', { name: 'Investigation' })
  await expect(workspace.getByText(/Sending the first message starts it/)).toBeVisible()
  await workspace.getByLabel('Model').selectOption('local-qwen')
  await workspace.getByLabel('Message', { exact: true }).fill('Why do checkout requests time out?')
  expect(backend.incidents[0]!.status).toBe('OPEN')
  await expectNoHorizontalScroll(page)

  backend.chatAnswer = { text: 'The connection pool is exhausted.', ending: 'done' }
  await press(workspace.getByRole('button', { name: 'Send and Start Investigation' }), testInfo)

  await expect(workspace.getByText('The connection pool is exhausted.')).toBeVisible()
  await expect(workspace.getByText('Reply from local-qwen')).toBeVisible()
  await expect(page.getByText('Changed status from Open to Investigating')).toBeVisible()
  expect(backend.incidents[0]!.status).toBe('INVESTIGATING')

  backend.chatAnswer = { text: 'Check the pool size and slow queries.', ending: 'done' }
  await workspace.getByLabel('Message', { exact: true }).fill('What should I check next?')
  await press(workspace.getByRole('button', { name: 'Send' }), testInfo)
  await expect(workspace.getByText('Check the pool size and slow queries.')).toBeVisible()
  expect(backend.investigationSends.at(-1)).toEqual({ prompt: 'What should I check next?', version: 1 })

  // A reload restores the model and the conversation from what was saved.
  await page.reload()
  await expect(workspace.getByLabel('Model')).toHaveValue('local-qwen')
  await expect(workspace.getByRole('list', { name: 'Conversation' }).getByRole('listitem')).toHaveCount(4)
  await expectNoHorizontalScroll(page)
})

test('a timeout keeps the draft and the investigation, and nothing is sent again on its own', async ({ page }, testInfo) => {
  const { backend, onCall, commerce } = setUp()
  backend.signIn(onCall)
  await backend.install(page)
  await reportIncident(page, commerce.id, testInfo)

  const workspace = page.getByRole('region', { name: 'Investigation' })
  await workspace.getByLabel('Model').selectOption('local-gemma')
  await workspace.getByLabel('Message', { exact: true }).fill('Why do checkout requests time out?')
  backend.chatAnswer = { text: '', ending: 'timeout' }
  await press(workspace.getByRole('button', { name: 'Send and Start Investigation' }), testInfo)

  await expect(workspace.getByRole('alert')).toContainText('The model did not answer in time.')
  await expect(workspace.getByText(/No reply: the model failed/)).toBeVisible()
  await expect(workspace.getByLabel('Message', { exact: true })).toHaveValue('Why do checkout requests time out?')
  expect(backend.incidents[0]!.status).toBe('INVESTIGATING')
  expect(backend.investigationSends).toHaveLength(1)
})

test('the investigator stops a streamed reply and finds what was kept after a reload', async ({ page }, testInfo) => {
  const { backend, onCall, commerce } = setUp()
  backend.signIn(onCall)
  await backend.install(page)
  await reportIncident(page, commerce.id, testInfo)

  const workspace = page.getByRole('region', { name: 'Investigation' })
  await expect(workspace.getByLabel('Show the reply as it is written')).toBeChecked()
  await workspace.getByLabel('Model').selectOption('local-gemma')
  await workspace.getByLabel('Message', { exact: true }).fill('Why do checkout requests time out?')
  backend.chatAnswer = { text: 'The connection pool is exhausted.', ending: 'done' }
  await press(workspace.getByRole('button', { name: 'Send and Start Investigation' }), testInfo)
  await expect(workspace.getByText('The connection pool is exhausted.')).toBeVisible()

  const incident = backend.incidents[0]!
  const session = backend.investigationSessions[0]!
  const release = backend.hold(
    `POST /api/v1/projects/${commerce.id}/incidents/${incident.id}/investigation-sessions/${session.id}/messages`,
  )
  await workspace.getByLabel('Message', { exact: true }).fill('Which queries hold connections?')
  await press(workspace.getByRole('button', { name: 'Send' }), testInfo)
  await expect(workspace.getByText('Waiting for the first words…')).toBeVisible()
  await expectNoHorizontalScroll(page)
  await press(workspace.getByRole('button', { name: 'Stop' }), testInfo)
  await expect(workspace.getByRole('button', { name: 'Stop' })).toHaveCount(0)

  // The server ends the stopped reply with the text it had saved.
  backend.chatAnswer = { text: 'Look at the queries that', ending: 'interrupted' }
  release()
  await expect.poll(() => session.messages.length).toBe(4)
  await page.reload()

  const stopped = workspace.getByRole('listitem', { name: 'Reply' }).last()
  await expect(stopped).toContainText('Look at the queries that')
  await expect(stopped).toContainText('Stopped before it finished.')
  await workspace.getByLabel('Message', { exact: true }).fill('Try again')
  await expect(workspace.getByRole('button', { name: 'Send' })).toBeEnabled()
})

test("a project owner reads the investigator's conversation but has no way to send", async ({ page }, testInfo) => {
  const { backend, owner, onCall, commerce } = setUp()
  backend.signIn(onCall)
  await backend.install(page)
  await reportIncident(page, commerce.id, testInfo)
  const workspace = page.getByRole('region', { name: 'Investigation' })
  await workspace.getByLabel('Model').selectOption('local-gemma')
  await workspace.getByLabel('Message', { exact: true }).fill('Why do checkout requests time out?')
  await press(workspace.getByRole('button', { name: 'Send and Start Investigation' }), testInfo)
  await expect(workspace.getByText(backend.chatAnswer.text)).toBeVisible()

  backend.signIn(owner)
  await page.reload()
  await expect(workspace.getByText(backend.chatAnswer.text)).toBeVisible()
  await expect(workspace.getByRole('listitem', { name: 'Message from Erin Park' })).toBeVisible()
  await expect(workspace.getByLabel('Message', { exact: true })).toHaveCount(0)
})

test('the investigator opens a second chat, renames it, switches its model, and a link reopens it', async ({ page }, testInfo) => {
  const { backend, owner, onCall, commerce } = setUp()
  backend.signIn(onCall)
  await backend.install(page)
  await reportIncident(page, commerce.id, testInfo)

  const workspace = page.getByRole('region', { name: 'Investigation' })
  await workspace.getByLabel('Model').selectOption('local-gemma')
  await workspace.getByLabel('Message', { exact: true }).fill('Why do checkout requests time out?')
  backend.chatAnswer = { text: 'The connection pool is exhausted.', ending: 'done' }
  await press(workspace.getByRole('button', { name: 'Send and Start Investigation' }), testInfo)
  await expect(workspace.getByText('The connection pool is exhausted.')).toBeVisible()

  // New Chat: an empty conversation with its own model. Nothing is sent to the model.
  const sendsBefore = backend.investigationSends.length
  await press(workspace.getByRole('button', { name: 'New Chat' }), testInfo)
  const dialog = page.getByRole('dialog', { name: 'New Chat' })
  await dialog.getByLabel('Model').selectOption('local-qwen')
  await dialog.getByLabel('Title (optional)').fill('Lock waits')
  await press(dialog.getByRole('button', { name: 'Create chat' }), testInfo)

  await expect(workspace.getByRole('heading', { name: 'Lock waits' })).toBeVisible()
  await expect(workspace.getByText('The connection pool is exhausted.')).toHaveCount(0)
  await expect(page).toHaveURL(/sessionId=/)
  expect(backend.investigationSends).toHaveLength(sendsBefore)
  await expectNoHorizontalScroll(page)

  await press(workspace.getByRole('button', { name: 'Rename Lock waits' }), testInfo)
  await workspace.getByLabel('Chat title').fill('Database locks')
  await press(workspace.getByRole('button', { name: 'Save' }), testInfo)
  await expect(workspace.getByRole('heading', { name: 'Database locks' })).toBeVisible()

  await workspace.getByLabel('Model').selectOption('local-gemma')
  await press(workspace.getByRole('button', { name: 'Change model' }), testInfo)
  await expect(workspace.getByRole('button', { name: 'Change model' })).toBeDisabled()
  backend.chatAnswer = { text: 'Look at pg_locks.', ending: 'done' }
  await workspace.getByLabel('Message', { exact: true }).fill('Which locks?')
  await press(workspace.getByRole('button', { name: 'Send' }), testInfo)
  await expect(workspace.getByText('Reply from local-gemma')).toBeVisible()

  // The link reopens this chat, for the owner too, read-only.
  const link = page.url()
  backend.signIn(owner)
  await page.goto(link)
  await expect(workspace.getByRole('heading', { name: 'Database locks' })).toBeVisible()
  await expect(workspace.getByText('Look at pg_locks.')).toBeVisible()
  await expect(workspace.getByRole('button', { name: /Rename/ })).toHaveCount(0)
  await expect(workspace.getByRole('button', { name: 'New Chat' })).toHaveCount(0)
  await workspace.getByLabel('Chat', { exact: true }).selectOption({ label: 'Investigation' })
  await expect(workspace.getByText('The connection pool is exhausted.')).toBeVisible()
  await expectNoHorizontalScroll(page)
})
