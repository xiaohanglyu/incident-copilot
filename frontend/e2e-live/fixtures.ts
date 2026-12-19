import { expect, test as base, type APIRequestContext, type APIResponse, type BrowserContext, type Page, type TestInfo } from '@playwright/test'

/** Test accounts in keycloak/incident-copilot-realm.json. alice is the first admin. */
export const ACCOUNTS = {
  alice: { username: 'alice', name: 'Alice Chen', email: 'alice@example.com' },
  bob: { username: 'bob', name: 'Bob Li', email: 'bob@example.com' },
  carol: { username: 'carol', name: 'Carol Diaz', email: 'carol@example.com' },
  dave: { username: 'dave', name: 'Dave Kim', email: 'dave@example.com' },
} as const
export type AccountName = keyof typeof ACCOUNTS

const PASSWORD = process.env.KEYCLOAK_TEST_USER_PASSWORD ?? ''

export type Project = { id: string; name: string; description: string | null; status: string }
type Grants = { content: unknown[] }

/** Authenticated requests in one user's browser context, with that context's CSRF token. */
export class Api {
  private csrf: { headerName: string; token: string } | null = null

  constructor(private readonly request: APIRequestContext) {}

  async send(method: 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE', path: string, body?: unknown): Promise<APIResponse> {
    const headers: Record<string, string> = {}
    if (method !== 'GET') {
      this.csrf ??= await (await this.request.get('/api/v1/csrf')).json()
      headers[this.csrf!.headerName] = this.csrf!.token
    }
    return this.request.fetch(path, { method, headers, data: body })
  }

  /** Sends a request that must succeed with the given status, and returns its body. */
  async expect<T>(status: number, method: Parameters<Api['send']>[0], path: string, body?: unknown): Promise<T> {
    const response = await this.send(method, path, body)
    expect(response.status(), `${method} ${path}`).toBe(status)
    return (status === 204 ? undefined : await response.json()) as T
  }
}

export type Actor = {
  account: (typeof ACCOUNTS)[AccountName]
  id: string
  context: BrowserContext
  page: Page
  api: Api
}

/** Starts at the app, signs in on the Keycloak page and returns to Home. */
export async function signIn(page: Page, account: AccountName) {
  await page.goto('/')
  await page.getByRole('link', { name: 'Sign in' }).click()
  await expect(page).toHaveURL(/\/realms\/incident-copilot\//)
  await page.locator('#username').fill(ACCOUNTS[account].username)
  await page.locator('#password').fill(PASSWORD)
  await page.locator('#kc-login').click()
  await expect(page).toHaveURL('http://localhost:5173/')
  await expect(page.getByRole('heading', { name: `Welcome, ${ACCOUNTS[account].name}` })).toBeVisible()
}

function contextOptions(testInfo: TestInfo) {
  const { viewport, isMobile, hasTouch, deviceScaleFactor, userAgent, baseURL } = testInfo.project.use
  return { viewport, isMobile, hasTouch, deviceScaleFactor, userAgent, baseURL }
}

export type Fixtures = {
  /** Signs an account in, in its own browser context with this project's viewport. */
  signInAs: (account: AccountName) => Promise<Actor>
  /** Registers a step that runs after the test, also when it fails. */
  restore: (step: () => Promise<unknown>) => void
}

export const test = base.extend<Fixtures>({
  restore: async ({}, use) => {
    const steps: (() => Promise<unknown>)[] = []
    await use((step) => steps.push(step))
    const failures: unknown[] = []
    for (const step of steps.reverse()) {
      await step().catch((error: unknown) => failures.push(error))
    }
    if (failures.length > 0) throw failures[0]
  },
  signInAs: async ({ browser }, use, testInfo) => {
    const contexts: BrowserContext[] = []
    await use(async (account) => {
      const context = await browser.newContext(contextOptions(testInfo))
      contexts.push(context)
      const page = await context.newPage()
      await signIn(page, account)
      const api = new Api(context.request)
      const { id } = await api.expect<{ id: string }>(200, 'GET', '/api/v1/me')
      return { account: ACCOUNTS[account], id, context, page, api }
    })
    for (const context of contexts) await context.close()
  },
})

export { expect }

/** A project name no other run or viewport uses. */
export function uniqueName(label: string, testInfo: TestInfo) {
  return `${label} ${testInfo.project.name} ${Date.now().toString(36)}${Math.random().toString(36).slice(2, 6)}`
}

/**
 * Creates a project through the API as an admin, and disables it after the test, which
 * removes every grant it gave.
 */
export async function createProject(
  admin: Actor,
  restore: Fixtures['restore'],
  name: string,
  owners: Actor[],
): Promise<Project> {
  const project = await admin.api.expect<Project>(201, 'POST', '/api/v1/projects', {
    name,
    description: 'Created by the live suite',
    ownerIds: owners.map((owner) => owner.id),
  })
  restore(() => disableProject(admin, project.id))
  return project
}

export async function disableProject(admin: Actor, projectId: string) {
  const response = await admin.api.send('PATCH', `/api/v1/projects/${projectId}/status`, { status: 'DISABLED' })
  expect([204, 409], `disable ${projectId}`).toContain(response.status())
}

export async function memberRoles(actor: Actor, projectId: string, userId: string): Promise<string[] | undefined> {
  const members = await actor.api.expect<{ content: { userId: string; roles: string[] }[] }>(
    200,
    'GET',
    `/api/v1/projects/${projectId}/members?page=0&size=100`,
  )
  return members.content.find((member) => member.userId === userId)?.roles.sort()
}

export async function expectNoGrants(actor: Actor) {
  const roles = await actor.api.expect<Grants>(200, 'GET', '/api/v1/me/roles?page=0&size=100')
  const permissions = await actor.api.expect<Grants>(200, 'GET', '/api/v1/me/permissions?page=0&size=100')
  expect(roles.content, `${actor.account.name}'s roles`).toEqual([])
  expect(permissions.content, `${actor.account.name}'s permissions`).toEqual([])
}

/** Opens the navigation (the drawer on phones) and runs an action inside it. */
export async function inNavigation<T>(page: Page, testInfo: TestInfo, action: (navigation: ReturnType<Page['locator']>) => Promise<T>) {
  if (!testInfo.project.use.isMobile) return action(page.locator('aside'))
  await page.getByRole('button', { name: 'Open navigation' }).tap()
  const drawer = page.getByRole('dialog', { name: 'Navigation' })
  await expect(drawer).toBeVisible()
  return action(drawer)
}
