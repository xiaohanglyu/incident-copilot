import { createProject, expect, test, uniqueName } from './fixtures'

const PROVIDER_URL = process.env.LIVE_MODEL_PROVIDER_URL ?? ''

type Incident = { id: string; status: string; version: number }
type ProviderRequest = { model: string; stream: boolean; outcome: string; messages: { role: string; content: string }[] }

/** What the test provider received with this marker in any message. */
async function providerRequests(marker: string): Promise<ProviderRequest[]> {
  const all = (await (await fetch(`${PROVIDER_URL}/requests`)).json()) as ProviderRequest[]
  return all.filter((request) => request.messages.some((message) => message.content.includes(marker)))
}

/**
 * The messages after the system prompt and the incident block, as role:content. The
 * server adds both to every investigation call (spec 011).
 */
function conversationOf(request: ProviderRequest): string[] {
  const [system, incident, ...rest] = request.messages
  expect(system?.role).toBe('system')
  expect(incident?.role).toBe('user')
  expect(incident?.content).toContain('<incident>')
  expect(incident?.content).toContain('"title" : "Checkout requests time out"')
  return rest.map((message) => `${message.role}:${message.content}`)
}

test('the investigator starts an investigation by chatting, follows up with history, and an owner only reads', async ({ signInAs, restore }, testInfo) => {
  expect(PROVIDER_URL, 'the runner sets LIVE_MODEL_PROVIDER_URL').not.toBe('')
  const bob = await signInAs('bob')
  const alice = await signInAs('alice')
  const project = await createProject(alice, restore, uniqueName('Investigation', testInfo), [bob])
  const marker = uniqueName('marker', testInfo).replaceAll(' ', '-')
  const incident = await bob.api.expect<Incident>(201, 'POST', `/api/v1/projects/${project.id}/incidents`, {
    title: 'Checkout requests time out',
    description: 'Customers cannot pay.',
    severity: 'SEV2',
  })
  const incidentPath = `/api/v1/projects/${project.id}/incidents/${incident.id}`

  // Bob, the investigator, sends the first message from OPEN.
  await bob.page.goto(`/projects/${project.id}/incidents/${incident.id}`)
  const workspace = bob.page.getByRole('region', { name: 'Investigation' })
  await workspace.getByLabel('Model').selectOption({ label: 'Live Test Chat' })
  await workspace.getByLabel('Message', { exact: true }).fill(`First ${marker}`)
  expect((await alice.api.expect<Incident>(200, 'GET', incidentPath)).status).toBe('OPEN')
  await workspace.getByRole('button', { name: 'Send and Start Investigation' }).click()

  await expect(workspace.getByText(`Echo: First ${marker}`)).toBeVisible()
  await expect(bob.page.getByText('Changed status from Open to Investigating')).toBeVisible()
  expect((await alice.api.expect<Incident>(200, 'GET', incidentPath)).status).toBe('INVESTIGATING')

  // The follow-up carries the earlier turn.
  await workspace.getByLabel('Message', { exact: true }).fill(`Second ${marker}`)
  await workspace.getByRole('button', { name: 'Send' }).click()
  await expect(workspace.getByText(`Echo: Second ${marker}`)).toBeVisible()
  const followUp = (await providerRequests(`Second ${marker}`)).at(-1)!
  expect(followUp.stream, 'streamed by default').toBe(true)
  expect(conversationOf(followUp)).toEqual([
    `user:First ${marker}`,
    `assistant:Echo: First ${marker}`,
    `user:Second ${marker}`,
  ])

  // After a reload, the conversation comes from the database, without another model call.
  const callsBefore = (await providerRequests(marker)).length
  await bob.page.reload()
  await expect(workspace.getByRole('list', { name: 'Conversation' }).getByRole('listitem')).toHaveCount(4)
  expect((await providerRequests(marker)).length).toBe(callsBefore)

  // Alice, an admin who is not the investigator, reads but cannot send.
  await alice.page.goto(`/projects/${project.id}/incidents/${incident.id}`)
  const aliceWorkspace = alice.page.getByRole('region', { name: 'Investigation' })
  await expect(aliceWorkspace.getByText(`Echo: Second ${marker}`)).toBeVisible()
  await expect(aliceWorkspace.getByLabel('Message', { exact: true })).toHaveCount(0)
  const session = await alice.api.expect<{ id: string; version: number }>(200, 'GET', `${incidentPath}/investigation-sessions/default`)
  const refused = await alice.api.send('POST', `${incidentPath}/investigation-sessions/${session.id}/messages`, {
    prompt: 'On his behalf',
    version: session.version,
  })
  expect(refused.status()).toBe(403)
})

test('the investigator stops a streamed reply, and the kept text stays out of the next prompt', async ({ signInAs, restore }, testInfo) => {
  expect(PROVIDER_URL, 'the runner sets LIVE_MODEL_PROVIDER_URL').not.toBe('')
  const bob = await signInAs('bob')
  const alice = await signInAs('alice')
  const project = await createProject(alice, restore, uniqueName('Investigation stop', testInfo), [bob])
  const marker = uniqueName('stop', testInfo).replaceAll(' ', '-')
  const incident = await bob.api.expect<Incident>(201, 'POST', `/api/v1/projects/${project.id}/incidents`, {
    title: 'Checkout requests time out',
    description: 'Customers cannot pay.',
    severity: 'SEV2',
  })

  await bob.page.goto(`/projects/${project.id}/incidents/${incident.id}`)
  const workspace = bob.page.getByRole('region', { name: 'Investigation' })
  await workspace.getByLabel('Model').selectOption({ label: 'Live Test Chat' })
  await workspace.getByLabel('Message', { exact: true }).fill(`[slow] ${marker}`)
  await workspace.getByRole('button', { name: 'Send and Start Investigation' }).click()

  // The reply shows word by word, then Stop ends it at the provider too.
  await expect(workspace.getByText(/word3 /)).toBeVisible()
  await workspace.getByRole('button', { name: 'Stop' }).click()
  await expect.poll(async () => (await providerRequests(marker)).at(-1)?.outcome).toBe('hung-up')

  await bob.page.reload()
  const stopped = workspace.getByRole('listitem', { name: 'Reply' })
  await expect(stopped).toContainText('word0 word1 word2 word3')
  await expect(stopped).toContainText('Stopped before it finished.')
  await expect(bob.page.getByText('Investigating', { exact: true }).first()).toBeVisible()

  await workspace.getByLabel('Message', { exact: true }).fill(`After ${marker}`)
  await workspace.getByRole('button', { name: 'Send' }).click()
  await expect(workspace.getByText(`Echo: After ${marker}`)).toBeVisible()
  const next = (await providerRequests(`After ${marker}`)).at(-1)!
  expect(conversationOf(next)).toEqual([`user:After ${marker}`])
})

test('a New Chat sends only its own messages, keeps its own model, and its link reopens it', async ({ signInAs, restore }, testInfo) => {
  expect(PROVIDER_URL, 'the runner sets LIVE_MODEL_PROVIDER_URL').not.toBe('')
  const bob = await signInAs('bob')
  const alice = await signInAs('alice')
  const project = await createProject(alice, restore, uniqueName('Investigation chats', testInfo), [bob])
  const marker = uniqueName('chats', testInfo).replaceAll(' ', '-')
  const incident = await bob.api.expect<Incident>(201, 'POST', `/api/v1/projects/${project.id}/incidents`, {
    title: 'Checkout requests time out',
    description: 'Customers cannot pay.',
    severity: 'SEV2',
  })

  await bob.page.goto(`/projects/${project.id}/incidents/${incident.id}`)
  const workspace = bob.page.getByRole('region', { name: 'Investigation' })
  await workspace.getByLabel('Model').selectOption({ label: 'Live Test Chat' })
  await workspace.getByLabel('Message', { exact: true }).fill(`Default ${marker}`)
  await workspace.getByRole('button', { name: 'Send and Start Investigation' }).click()
  await expect(workspace.getByText(`Echo: Default ${marker}`)).toBeVisible()

  await workspace.getByRole('button', { name: 'New Chat' }).click()
  const dialog = bob.page.getByRole('dialog', { name: 'New Chat' })
  await dialog.getByLabel('Model').selectOption({ label: 'Live Test Chat' })
  await dialog.getByLabel('Title (optional)').fill(`Locks ${marker}`)
  await dialog.getByRole('button', { name: 'Create chat' }).click()
  await expect(workspace.getByRole('heading', { name: `Locks ${marker}` })).toBeVisible()

  await workspace.getByLabel('Message', { exact: true }).fill(`Second chat ${marker}`)
  await workspace.getByRole('button', { name: 'Send' }).click()
  await expect(workspace.getByText(`Echo: Second chat ${marker}`)).toBeVisible()
  const first = (await providerRequests(`Second chat ${marker}`)).at(-1)!
  expect(conversationOf(first)).toEqual([`user:Second chat ${marker}`])

  // The link reopens the second chat after a reload; the default chat is still there.
  await bob.page.reload()
  await expect(workspace.getByRole('heading', { name: `Locks ${marker}` })).toBeVisible()
  await expect(workspace.getByText(`Echo: Second chat ${marker}`)).toBeVisible()
  await workspace.getByLabel('Chat', { exact: true }).selectOption({ label: 'Investigation' })
  await expect(workspace.getByText(`Echo: Default ${marker}`)).toBeVisible()
})
