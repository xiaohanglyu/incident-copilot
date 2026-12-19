import { expect, test, type Page, type TestInfo } from '@playwright/test'
import { MockBackend, project, user, type MockModel } from './mock-backend'
import { expectNoHorizontalScroll, inNavigation, press } from './viewport'

function chatBackend() {
  const dana = user('Dana Stakeholder')
  const checkout = project('Checkout', 'admin')
  const billing = project('Billing', 'admin')
  const archived = project('Archived', 'admin', { status: 'DISABLED' })
  const backend = new MockBackend()
    .addUser(dana)
    .addProject(checkout, { [dana.id]: ['STAKEHOLDER'] })
    .addProject(billing, { [dana.id]: ['STAKEHOLDER'] })
    .addProject(archived, { [dana.id]: ['STAKEHOLDER'] })
  backend.modelProviders.push(
    { id: 'primary', name: 'Primary', type: 'OPENAI_COMPATIBLE', enabled: true, credentialStatus: 'CONFIGURED' },
    { id: 'missing', name: 'Missing', type: 'OPENAI_COMPATIBLE', enabled: true, credentialStatus: 'MISSING' },
  )
  const model = (id: string, providerId: string, displayName: string): MockModel => ({
    id,
    providerId,
    name: id,
    displayName,
    contextWindow: 8192,
    maxOutputTokens: 1024,
    tokenizer: 't',
    enabled: true,
  })
  backend.models.push(
    model('primary-chat', 'primary', 'Team Chat'),
    model('primary-mini', 'primary', 'Team Chat'),
    model('missing-chat', 'missing', 'Hidden Chat'),
  )
  backend.signIn(dana)
  return { backend, checkout, billing, archived }
}

async function openChat(page: Page, testInfo: TestInfo, projectId: string) {
  await page.goto(`/projects/${projectId}`)
  await inNavigation(page, testInfo, (navigation) => press(navigation.getByRole('link', { name: 'Project Chat' }), testInfo))
  await expect(page).toHaveURL(`/projects/${projectId}/chat`)
}

test('a stakeholder chats with a model, streamed and whole, without project data', async ({ page }, testInfo) => {
  const { backend, checkout } = chatBackend()
  await backend.install(page)

  await openChat(page, testInfo, checkout.id)
  await expect(page.getByRole('heading', { name: 'Checkout' })).toBeVisible()
  await expect(page.getByText(/does not see this project's data/)).toBeVisible()

  const modelSelect = page.getByLabel('Model')
  await expect(modelSelect.getByRole('option')).toHaveText(['Choose a model…', 'Team Chat (primary-chat)', 'Team Chat (primary-mini)'])
  const send = page.getByRole('button', { name: 'Send' })
  await expect(send).toBeDisabled()

  await modelSelect.selectOption('primary-mini')
  await page.getByLabel('Prompt').fill('Explain this update:\nRequest latency has recovered.')
  await press(send, testInfo)

  const reply = page.getByRole('region', { name: 'Reply' })
  await expect(reply).toContainText('Requests are back to their usual speed.')
  await expect(reply.getByText('Incomplete')).toHaveCount(0)
  await expectNoHorizontalScroll(page)

  backend.chatAnswer = { text: 'A complete second answer.', ending: 'done' }
  await page.getByLabel('Show the reply as it is written').uncheck()
  await press(send, testInfo)
  await expect(reply).toContainText('A complete second answer.')
  await expect(reply).not.toContainText('Requests are back')

  expect(backend.chatRequests.map((request) => request.accept)).toEqual([
    expect.stringContaining('text/event-stream'),
    expect.stringContaining('application/json'),
  ])
  expect(backend.chatRequests[0]!.body).toEqual({ modelId: 'primary-mini', prompt: 'Explain this update:\nRequest latency has recovered.' })
})

test('Stop ends a pending reply and the next Send works', async ({ page }, testInfo) => {
  const { backend, checkout } = chatBackend()
  await backend.install(page)
  await openChat(page, testInfo, checkout.id)

  const release = backend.hold(`POST /api/v1/projects/${checkout.id}/chat/messages`)
  await page.getByLabel('Model').selectOption('primary-chat')
  await page.getByLabel('Prompt').fill('Hello')
  await press(page.getByRole('button', { name: 'Send' }), testInfo)

  const reply = page.getByRole('region', { name: 'Reply' })
  await expect(reply.getByText('Generating…')).toBeVisible()
  await expect(page.getByRole('button', { name: 'Send' })).toBeDisabled()
  await press(page.getByRole('button', { name: 'Stop' }), testInfo)

  await expect(reply.getByText('Stopped.')).toBeVisible()
  await expect(reply.getByText('Incomplete')).toBeVisible()
  release()

  await press(page.getByRole('button', { name: 'Send' }), testInfo)
  await expect(reply).toContainText('Requests are back to their usual speed.')
  await expect(reply.getByText('Incomplete')).toHaveCount(0)
})

test('a timeout or a broken stream keeps the partial text, marked incomplete', async ({ page }, testInfo) => {
  const { backend, checkout } = chatBackend()
  await backend.install(page)
  await openChat(page, testInfo, checkout.id)
  await page.getByLabel('Model').selectOption('primary-chat')
  await page.getByLabel('Prompt').fill('Hello')
  const reply = page.getByRole('region', { name: 'Reply' })

  backend.chatAnswer = { text: 'Half of an answer', ending: 'timeout' }
  await press(page.getByRole('button', { name: 'Send' }), testInfo)
  await expect(reply.getByText('The model took too long')).toBeVisible()
  await expect(reply).toContainText('Half of an answer')
  await expect(reply.getByText('mock-timeout')).toBeVisible()
  await expect(reply.getByText('Incomplete')).toBeVisible()

  backend.chatAnswer = { text: 'Cut off here', ending: 'interrupted' }
  await press(page.getByRole('button', { name: 'Send' }), testInfo)
  await expect(reply).toContainText('Cut off here')
  await expect(reply).toContainText('stopped before it finished')
  await expect(reply.getByText('Incomplete')).toBeVisible()
  await expectNoHorizontalScroll(page)
  expect(backend.chatRequests).toHaveLength(2)
})

test('switching projects mid-reply clears it, and late output never shows', async ({ page }, testInfo) => {
  const { backend, checkout, billing } = chatBackend()
  await backend.install(page)
  await openChat(page, testInfo, checkout.id)

  const release = backend.hold(`POST /api/v1/projects/${checkout.id}/chat/messages`)
  backend.chatAnswer = { text: 'Checkout only answer', ending: 'done' }
  await page.getByLabel('Model').selectOption('primary-chat')
  await page.getByLabel('Prompt').fill('About checkout')
  await press(page.getByRole('button', { name: 'Send' }), testInfo)
  await expect(page.getByText('Generating…')).toBeVisible()

  await inNavigation(page, testInfo, (navigation) => navigation.getByLabel('Current project').selectOption(billing.id))
  await expect(page).toHaveURL(`/projects/${billing.id}`)
  await inNavigation(page, testInfo, (navigation) => press(navigation.getByRole('link', { name: 'Project Chat' }), testInfo))
  await expect(page.getByRole('heading', { name: 'Billing' })).toBeVisible()
  release()

  await expect(page.getByLabel('Prompt')).toHaveValue('')
  await expect(page.getByLabel('Model')).toHaveValue('')
  await page.waitForTimeout(300)
  await expect(page.getByText('Checkout only answer')).toHaveCount(0)
  await expect(page.getByRole('region', { name: 'Reply' })).toHaveCount(0)
})

test('a disabled project has no Project Chat', async ({ page }, testInfo) => {
  const { backend, archived } = chatBackend()
  await backend.install(page)

  await page.goto(`/projects/${archived.id}/chat`)
  await expect(page.getByRole('link', { name: 'Project Chat' })).toHaveCount(0)
  // Members lose a disabled project's grants, so the page refuses them outright.
  await expect(page.getByRole('heading', { name: "You don't have access to this page" })).toBeVisible()
  await inNavigation(page, testInfo, async (navigation) => {
    await expect(navigation.getByRole('link', { name: 'Project Chat' })).toHaveCount(0)
  })
})
