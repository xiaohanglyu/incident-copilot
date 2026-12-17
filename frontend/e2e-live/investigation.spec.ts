import { createProject, expect, test, uniqueName } from './fixtures'

const PROVIDER_URL = process.env.LIVE_MODEL_PROVIDER_URL ?? ''

type Incident = { id: string; status: string; version: number }
type ProviderRequest = { model: string; messages: { role: string; content: string }[] }

/** What the test provider received with this marker in any message. */
async function providerRequests(marker: string): Promise<ProviderRequest[]> {
  const all = (await (await fetch(`${PROVIDER_URL}/requests`)).json()) as ProviderRequest[]
  return all.filter((request) => request.messages.some((message) => message.content.includes(marker)))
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
  expect(followUp.messages.map((message) => `${message.role}:${message.content}`)).toEqual([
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
