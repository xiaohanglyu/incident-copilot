import { createProject, expect, expectNoGrants, inNavigation, test, uniqueName, type Actor, type Fixtures } from './fixtures'

const PROVIDER_URL = process.env.LIVE_MODEL_PROVIDER_URL ?? ''
const denied = "You don't have access to this page"

type ProviderRequest = {
  model: string
  messages: { role: string; content: string }[]
  stream: boolean
  hasAuthorization: boolean
  fields: string[]
  outcome: 'pending' | 'finished' | 'hung-up'
}

/** What the test provider received with this marker in its prompt. */
async function providerRequests(marker: string): Promise<ProviderRequest[]> {
  const all = (await (await fetch(`${PROVIDER_URL}/requests`)).json()) as ProviderRequest[]
  return all.filter((request) => request.messages.some((message) => message.content.includes(marker)))
}

/** Adds Carol to the project as a stakeholder; the project's disable at the end removes her. */
async function addStakeholder(owner: Actor, carol: Actor, projectId: string, restore: Fixtures['restore']) {
  await owner.api.expect(201, 'POST', `/api/v1/projects/${projectId}/members`, { userId: carol.id, roles: ['STAKEHOLDER'] })
  restore(async () => {
    const response = await owner.api.send('DELETE', `/api/v1/projects/${projectId}/members/${carol.id}`)
    expect([204, 403, 404], 'remove Carol').toContain(response.status())
  })
}

test('a stakeholder chats with the test model, which gets only the current prompt', async ({ signInAs, restore }, testInfo) => {
  expect(PROVIDER_URL, 'the runner sets LIVE_MODEL_PROVIDER_URL').not.toBe('')
  const carol = await signInAs('carol')
  const bob = await signInAs('bob')
  const alice = await signInAs('alice')
  await expectNoGrants(carol)
  restore(() => expectNoGrants(carol))
  const project = await createProject(alice, restore, uniqueName('Chat', testInfo), [bob])
  await addStakeholder(bob, carol, project.id, restore)
  const { page } = carol
  const marker = uniqueName('marker', testInfo).replaceAll(' ', '-')
  const firstPrompt = `Explain ${marker} plainly:\nRequest latency has recovered.`
  const secondPrompt = `And now ${marker}?`

  await page.goto(`/projects/${project.id}`)
  await inNavigation(page, testInfo, (navigation) => navigation.getByRole('link', { name: 'Project Chat' }).click())
  await expect(page.getByRole('heading', { name: project.name })).toBeVisible()
  await expect(page.getByText(/does not see this project's data/)).toBeVisible()

  await page.getByLabel('Model').selectOption({ label: 'Live Test Chat' })
  await page.getByLabel('Prompt').fill(firstPrompt)
  await page.getByRole('button', { name: 'Send' }).click()
  const reply = page.getByRole('region', { name: 'Reply' })
  await expect(reply).toContainText(`Echo: Explain ${marker} plainly: Request latency has recovered.`)
  await expect(reply.getByText('Incomplete')).toHaveCount(0)

  await page.getByLabel('Show the reply as it is written').uncheck()
  await page.getByLabel('Prompt').fill(secondPrompt)
  await page.getByRole('button', { name: 'Send' }).click()
  await expect(reply).toContainText(`Echo: ${secondPrompt}`)
  await expect(reply).not.toContainText('Request latency')

  const received = await providerRequests(marker)
  expect(received.map((request) => request.stream)).toEqual([true, false])
  expect(received.map((request) => request.messages)).toEqual([
    [{ role: 'user', content: firstPrompt }],
    [{ role: 'user', content: secondPrompt }],
  ])
  for (const request of received) {
    expect(request.model).toBe('live-test-model')
    expect(request.hasAuthorization).toBe(false)
    expect(request.fields).not.toContain('user')
    expect(request.fields).not.toContain('tools')
    expect(JSON.stringify(request)).not.toContain(project.id)
    expect(JSON.stringify(request)).not.toContain(carol.id)
  }

  // Chatting grants nothing else: the registry stays admin-only.
  expect((await carol.api.send('GET', '/api/v1/models')).status()).toBe(403)
})

test('chat stays inside the user’s projects, and switching mid-reply drops it', async ({ signInAs, restore }, testInfo) => {
  const carol = await signInAs('carol')
  const bob = await signInAs('bob')
  const alice = await signInAs('alice')
  await expectNoGrants(carol)
  restore(() => expectNoGrants(carol))
  const first = await createProject(alice, restore, uniqueName('Chat first', testInfo), [bob])
  const second = await createProject(alice, restore, uniqueName('Chat second', testInfo), [bob])
  const outside = await createProject(alice, restore, uniqueName('Chat outside', testInfo), [bob])
  await addStakeholder(bob, carol, first.id, restore)
  await addStakeholder(bob, carol, second.id, restore)
  const { page } = carol
  const marker = uniqueName('slow', testInfo).replaceAll(' ', '-')

  // A project she is not in: refused in the UI and by the server, before any model call.
  await page.goto(`/projects/${outside.id}/chat`)
  await expect(page.getByRole('heading', { name: denied })).toBeVisible()
  expect((await carol.api.send('GET', `/api/v1/projects/${outside.id}/models`)).status()).toBe(403)
  const refused = await carol.api.send('POST', `/api/v1/projects/${outside.id}/chat/messages`, {
    modelId: 'live-test-chat',
    prompt: `${marker} outside`,
  })
  expect(refused.status()).toBe(403)

  // A long reply in the first project, then a switch to the second.
  await page.goto(`/projects/${first.id}/chat`)
  await page.getByLabel('Model').selectOption({ label: 'Live Test Chat' })
  await page.getByLabel('Prompt').fill(`[slow] ${marker}`)
  await page.getByRole('button', { name: 'Send' }).click()
  const reply = page.getByRole('region', { name: 'Reply' })
  await expect(reply).toContainText('word2')

  await inNavigation(page, testInfo, (navigation) => navigation.getByLabel('Current project').selectOption(second.id))
  await expect(page).toHaveURL(`/projects/${second.id}`)
  await inNavigation(page, testInfo, (navigation) => navigation.getByRole('link', { name: 'Project Chat' }).click())
  await expect(page.getByRole('heading', { name: second.name })).toBeVisible()
  await expect(page.getByLabel('Prompt')).toHaveValue('')
  await expect(page.getByLabel('Model')).toHaveValue('')
  await expect(page.getByRole('region', { name: 'Reply' })).toHaveCount(0)

  // The backend notices the browser left and closes the model call; nothing else arrives.
  await expect.poll(async () => (await providerRequests(marker)).map((request) => request.outcome), { timeout: 10_000 }).toEqual([
    'hung-up',
  ])
  await expect(page.getByText('word2')).toHaveCount(0)
})
