import type { Page, Route } from '@playwright/test'

// A stateful stand-in for the 002 and 003 APIs, enforcing their rules, so browser tests can
// cover every role and failure without Keycloak. The live suite in e2e-live checks the real stack.

export type MockUser = {
  id: string
  displayName: string | null
  email: string | null
  status: 'ACTIVE' | 'DISABLED'
  globalRoles: string[]
  lastLoginAt: string | null
  createdAt: string
}

export type MockProject = {
  id: string
  name: string
  description: string | null
  status: 'ACTIVE' | 'DISABLED'
  createdBy: string
  createdAt: string
  updatedAt: string
}

const OWNER_PERMISSIONS = ['VIEW_PROJECT', 'MANAGE_PROJECT_METADATA', 'MANAGE_PROJECT_MEMBERS']
const ADMIN_PERMISSIONS = ['MANAGE_USERS_AND_ROLES', 'MANAGE_PROJECTS', 'MANAGE_MODEL_CONFIGURATION', ...OWNER_PERMISSIONS]
const PROJECT_ROLES = ['PROJECT_OWNER', 'ON_CALL_ENGINEER', 'STAKEHOLDER']
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i

let sequence = 0
export function uuid(prefix: string): string {
  sequence += 1
  const hex = (prefix.charCodeAt(0).toString(16) + sequence.toString(16)).padStart(12, '0').slice(-12)
  return `00000000-0000-4000-8000-${hex}`
}

export function user(name: string, overrides: Partial<MockUser> = {}): MockUser {
  return {
    id: uuid(name),
    displayName: name,
    email: `${name.toLowerCase().replace(/\s+/g, '.')}@example.com`,
    status: 'ACTIVE',
    globalRoles: [],
    lastLoginAt: '2026-12-01T09:00:00Z',
    createdAt: '2026-11-01T09:00:00Z',
    ...overrides,
  }
}

export function project(name: string, createdBy: string, overrides: Partial<MockProject> = {}): MockProject {
  return {
    id: uuid(name),
    name,
    description: `${name} services`,
    status: 'ACTIVE',
    createdBy,
    createdAt: '2026-11-02T09:00:00Z',
    updatedAt: '2026-11-02T09:00:00Z',
    ...overrides,
  }
}

export type MockModelProvider = {
  id: string
  name: string
  type: string
  enabled: boolean
  credentialStatus: 'NOT_REQUIRED' | 'CONFIGURED' | 'MISSING'
}

export type MockModel = {
  id: string
  providerId: string
  name: string
  displayName: string
  contextWindow: number
  maxOutputTokens: number
  tokenizer: string
  enabled: boolean
}

type Reply = { status: number; body?: unknown; eventStream?: string }

/** How the mock answers a chat prompt: the reply text, and how a stream of it ends. */
export type MockChatAnswer = { text: string; ending: 'done' | 'timeout' | 'interrupted' }

/** A prompt as the mock received it. */
export type MockChatRequest = { projectId: string; accept: string; body: unknown }
const error = (status: number, code: string, message = code): Reply => ({ status, body: { code, message, requestId: `mock-${code}` } })

export class MockBackend {
  readonly users: MockUser[] = []
  readonly projects: MockProject[] = []
  /** projectId → userId → roles */
  readonly members = new Map<string, Map<string, string[]>>()
  /** The model registry, as models.yml would configure it. Read-only. */
  readonly modelProviders: MockModelProvider[] = []
  readonly models: MockModel[] = []
  chatAnswer: MockChatAnswer = { text: 'Requests are back to their usual speed.', ending: 'done' }
  readonly chatRequests: MockChatRequest[] = []
  currentUserId: string | null = null
  readonly logoutTokens: string[] = []
  private readonly held = new Map<string, Promise<void>>()

  addUser(...users: MockUser[]) {
    this.users.push(...users)
    return this
  }

  addProject(value: MockProject, roles: Record<string, string[]>) {
    this.projects.push(value)
    this.members.set(value.id, new Map(Object.entries(roles)))
    return this
  }

  signIn(account: MockUser) {
    this.currentUserId = account.id
  }

  /**
   * Holds every "METHOD /path" request until the returned function is called. Development
   * builds may send a request twice, so all of them wait.
   */
  hold(key: string): () => void {
    let release!: () => void
    this.held.set(key, new Promise<void>((resolve) => (release = resolve)))
    return () => {
      this.held.delete(key)
      release()
    }
  }

  rolesOf(projectId: string, userId: string): string[] {
    return this.members.get(projectId)?.get(userId) ?? []
  }

  async install(page: Page) {
    await page.route(
      (url) => /^\/(api|logout|signed-out\.html)/.test(url.pathname),
      (route) => this.handle(route),
    )
  }

  private async handle(route: Route) {
    const request = route.request()
    const url = new URL(request.url())
    const key = `${request.method()} ${url.pathname}`
    const hold = this.held.get(key)
    if (hold) await hold
    if (url.pathname === '/logout') {
      const token = new URLSearchParams(request.postData() ?? '').get('_csrf')
      if (token) this.logoutTokens.push(token)
      this.currentUserId = null
      // The real backend answers 303 to the identity provider, which returns to /signed-out.html.
      // Playwright cannot route requests that follow a redirect, so answer with that page directly.
      return route.fulfill({ status: 200, contentType: 'text/html', body: '<h1>You are signed out</h1><a href="/">Back</a>' })
    }
    if (url.pathname === '/signed-out.html') {
      return route.fulfill({ status: 200, contentType: 'text/html', body: '<h1>You are signed out</h1><a href="/">Back</a>' })
    }
    let body: unknown
    try {
      body = request.postDataJSON()
    } catch {
      body = undefined
    }
    const reply = this.answer(request.method(), url.pathname, url.searchParams, body, request.headers())
    const contentType = reply.eventStream === undefined ? 'application/json' : 'text/event-stream;charset=UTF-8'
    try {
      await route.fulfill({
        status: reply.status,
        headers: { 'Content-Type': contentType, 'X-Request-ID': `mock-${Date.now()}`, 'Cache-Control': 'no-store' },
        body: reply.eventStream ?? (reply.body === undefined ? '' : JSON.stringify(reply.body)),
      })
    } catch {
      // The page already gave up on a held request, for example by pressing Stop.
    }
  }

  private get me(): MockUser | undefined {
    return this.users.find((candidate) => candidate.id === this.currentUserId && candidate.status === 'ACTIVE')
  }

  private isAdmin(account: MockUser) {
    return account.globalRoles.includes('ADMIN')
  }

  private grantsOf(account: MockUser) {
    const roles: { role: string; projectId: string | null }[] = []
    const permissions: { permission: string; scope: string; projectId: string | null }[] = []
    if (this.isAdmin(account)) {
      roles.push({ role: 'ADMIN', projectId: null })
      for (const permission of ADMIN_PERMISSIONS) permissions.push({ permission, scope: 'ALL', projectId: null })
    }
    for (const value of this.projects.filter((candidate) => candidate.status === 'ACTIVE')) {
      for (const role of this.rolesOf(value.id, account.id)) {
        roles.push({ role, projectId: value.id })
        const granted = role === 'PROJECT_OWNER' ? OWNER_PERMISSIONS : ['VIEW_PROJECT']
        for (const permission of granted) {
          if (!permissions.some((grant) => grant.permission === permission && grant.projectId === value.id)) {
            permissions.push({ permission, scope: 'PROJECT', projectId: value.id })
          }
        }
      }
    }
    return { roles, permissions }
  }

  private can(account: MockUser, permission: string, projectId: string | null) {
    return this.grantsOf(account).permissions.some(
      (grant) => grant.permission === permission && (grant.projectId === null || grant.projectId === projectId),
    )
  }

  private page<T>(items: T[], search: URLSearchParams): Reply {
    const pageNumber = Number(search.get('page') ?? 0)
    const size = Number(search.get('size') ?? 10)
    if (size > 100 || size < 1 || pageNumber < 0) return error(400, 'INVALID_REQUEST')
    return {
      status: 200,
      body: {
        content: items.slice(pageNumber * size, (pageNumber + 1) * size),
        page: pageNumber,
        size,
        totalElements: items.length,
        totalPages: Math.ceil(items.length / size),
      },
    }
  }

  private memberView(projectId: string, userId: string) {
    const account = this.users.find((candidate) => candidate.id === userId)!
    return {
      userId,
      displayName: account.displayName,
      email: account.email,
      status: account.status,
      roles: [...this.rolesOf(projectId, userId)].sort(),
    }
  }

  private hasOtherActiveOwner(projectId: string, userId: string) {
    return [...(this.members.get(projectId) ?? new Map()).entries()].some(
      ([memberId, roles]) =>
        memberId !== userId &&
        roles.includes('PROJECT_OWNER') &&
        this.users.find((candidate) => candidate.id === memberId)?.status === 'ACTIVE',
    )
  }

  private answer(method: string, path: string, search: URLSearchParams, body: unknown, headers: Record<string, string>): Reply {
    const me = this.me
    if (!me) return error(401, 'UNAUTHENTICATED', 'Sign in first.')
    if (method !== 'GET' && headers['x-csrf-token'] !== 'mock-csrf-token') return error(403, 'FORBIDDEN', 'Invalid CSRF token.')
    const input = (body ?? {}) as Record<string, unknown>

    if (method === 'GET' && path === '/api/v1/me') return { status: 200, body: { id: me.id, displayName: me.displayName, email: me.email } }
    if (method === 'GET' && path === '/api/v1/csrf') return { status: 200, body: { headerName: 'X-CSRF-TOKEN', token: 'mock-csrf-token' } }
    if (method === 'GET' && path === '/api/v1/me/roles') return this.page(this.grantsOf(me).roles, search)
    if (method === 'GET' && path === '/api/v1/me/permissions') return this.page(this.grantsOf(me).permissions, search)

    if (path === '/api/v1/projects') {
      if (method === 'GET') {
        const visible = this.isAdmin(me)
          ? this.projects
          : this.projects.filter((candidate) => candidate.status === 'ACTIVE' && this.rolesOf(candidate.id, me.id).length > 0)
        return this.page(visible, search)
      }
      if (!this.isAdmin(me)) return error(403, 'FORBIDDEN')
      const ownerIds = (input.ownerIds as string[]) ?? []
      if (ownerIds.includes(me.id)) return error(409, 'SELF_MODIFICATION_NOT_ALLOWED')
      if (this.projects.some((candidate) => candidate.name === input.name)) return error(409, 'PROJECT_NAME_ALREADY_EXISTS')
      const created = project(String(input.name), me.id, { description: (input.description as string | null) ?? null })
      this.addProject(created, Object.fromEntries(ownerIds.map((id) => [id, ['PROJECT_OWNER']])))
      return { status: 201, body: created }
    }

    const projectMatch = path.match(/^\/api\/v1\/projects\/([^/]+)(\/status|\/members(?:\/([^/]+)(\/roles)?)?)?$/)
    if (projectMatch) {
      const [, projectId, rest, memberId, rolesSuffix] = projectMatch
      const target = this.projects.find((candidate) => candidate.id === projectId)
      if (!rest) {
        if (!this.can(me, 'VIEW_PROJECT', projectId!) || !target) return error(403, 'FORBIDDEN')
        if (method === 'GET') return { status: 200, body: target }
        if (!this.can(me, 'MANAGE_PROJECT_METADATA', projectId!)) return error(403, 'FORBIDDEN')
        if (this.projects.some((candidate) => candidate.name === input.name && candidate.id !== projectId)) {
          return error(409, 'PROJECT_NAME_ALREADY_EXISTS')
        }
        Object.assign(target, { name: input.name ?? target.name, description: input.description ?? null })
        return { status: 200, body: target }
      }
      if (rest === '/status') {
        if (!this.isAdmin(me) || !target) return error(403, 'FORBIDDEN')
        if (input.status === 'ACTIVE' && !this.hasOtherActiveOwner(target.id, '')) return error(409, 'LAST_ACTIVE_PROJECT_OWNER')
        target.status = input.status as MockProject['status']
        return { status: 204 }
      }
      if (!this.can(me, 'MANAGE_PROJECT_MEMBERS', projectId!) || !target) return error(403, 'FORBIDDEN')
      const projectMembers = this.members.get(target.id)!
      if (!memberId && method === 'GET') {
        return this.page([...projectMembers.keys()].sort().map((id) => this.memberView(target.id, id)), search)
      }
      if (!memberId && method === 'POST') {
        const roles = input.roles as string[]
        if ((input.email === undefined) === (input.userId === undefined)) return error(400, 'INVALID_REQUEST')
        if (!roles?.length || roles.some((role) => !PROJECT_ROLES.includes(role))) return error(400, 'INVALID_ROLE')
        let account: MockUser | undefined
        if (typeof input.userId === 'string') {
          if (!UUID.test(input.userId)) return error(400, 'INVALID_REQUEST')
          account = this.users.find((candidate) => candidate.id === input.userId)
        } else {
          const email = String(input.email).trim().toLowerCase()
          const matches = this.users.filter((candidate) => candidate.email?.toLowerCase() === email)
          if (matches.length > 1) return error(409, 'AMBIGUOUS_EMAIL')
          account = matches[0]
        }
        if (!account) return error(404, 'USER_NOT_FOUND')
        if (account.id === me.id) return error(409, 'SELF_MODIFICATION_NOT_ALLOWED')
        if (projectMembers.has(account.id)) return error(409, 'ALREADY_PROJECT_MEMBER')
        if (account.status === 'DISABLED') return error(409, 'USER_DISABLED')
        projectMembers.set(account.id, [...roles])
        return { status: 201, body: this.memberView(target.id, account.id) }
      }
      if (memberId === me.id) return error(409, 'SELF_MODIFICATION_NOT_ALLOWED')
      const current = projectMembers.get(memberId!)
      const memberStatus = this.users.find((candidate) => candidate.id === memberId)?.status
      const isLastOwner =
        current?.includes('PROJECT_OWNER') && memberStatus === 'ACTIVE' && target.status === 'ACTIVE' && !this.hasOtherActiveOwner(target.id, memberId!)
      if (rolesSuffix && method === 'PUT') {
        const roles = input.roles as string[]
        if (!roles.includes('PROJECT_OWNER') && isLastOwner) return error(409, 'LAST_ACTIVE_PROJECT_OWNER')
        projectMembers.set(memberId!, [...roles])
        return { status: 204 }
      }
      if (!rolesSuffix && method === 'DELETE') {
        if (!current) return error(404, 'USER_NOT_FOUND')
        if (isLastOwner) return error(409, 'LAST_ACTIVE_PROJECT_OWNER')
        projectMembers.delete(memberId!)
        return { status: 204 }
      }
    }

    if (path === '/api/v1/users' && method === 'GET') {
      if (!this.isAdmin(me)) return error(403, 'FORBIDDEN')
      const same = (value: string | null, filter: string | null) => !filter || value?.toLowerCase() === filter.toLowerCase()
      const found = this.users.filter(
        (candidate) =>
          same(candidate.id, search.get('id')) &&
          same(candidate.email, search.get('email')) &&
          same(candidate.displayName, search.get('displayName')) &&
          (!search.get('status') || candidate.status === search.get('status')) &&
          (!search.get('role') ||
            candidate.globalRoles.includes(search.get('role')!) ||
            [...this.members.values()].some((roles) => roles.get(candidate.id)?.includes(search.get('role')!))),
      )
      const [field, direction] = (search.get('sort') ?? 'createdAt,desc').split(',')
      const sign = direction === 'asc' ? 1 : -1
      found.sort((left, right) => sign * String(left[field as keyof MockUser] ?? '').localeCompare(String(right[field as keyof MockUser] ?? '')))
      return this.page(found, search)
    }

    if (path.startsWith('/api/v1/model') && method === 'GET') return this.answerRegistry(me, path, search)

    const chatMatch = path.match(/^\/api\/v1\/projects\/([^/]+)\/(models|chat\/messages)$/)
    if (chatMatch) return this.answerChat(me, chatMatch[1]!, chatMatch[2]!, method, search, input, headers)

    const userMatch = path.match(/^\/api\/v1\/users\/([^/]+)(\/roles|\/status)?$/)
    if (userMatch) {
      if (!this.isAdmin(me)) return error(403, 'FORBIDDEN')
      const [, userId, action] = userMatch
      const target = this.users.find((candidate) => candidate.id === userId)
      if (!target) return error(404, 'USER_NOT_FOUND')
      if (!action && method === 'GET') {
        return { status: 200, body: { ...target, updatedAt: target.createdAt, disabledAt: null, disabledBy: null } }
      }
      if (target.id === me.id) return error(409, 'SELF_MODIFICATION_NOT_ALLOWED')
      const isLastAdmin =
        this.isAdmin(target) && target.status === 'ACTIVE' && !this.users.some((other) => other.id !== target.id && this.isAdmin(other) && other.status === 'ACTIVE')
      if (action === '/roles' && method === 'PUT') {
        const roles = input.roles as string[]
        if (!roles.includes('ADMIN') && isLastAdmin) return error(409, 'LAST_ACTIVE_ADMIN')
        target.globalRoles = [...roles]
        return { status: 204 }
      }
      if (action === '/status' && method === 'PATCH') {
        if (input.status === 'DISABLED' && isLastAdmin) return error(409, 'LAST_ACTIVE_ADMIN')
        target.status = input.status as MockUser['status']
        return { status: 204 }
      }
    }
    return error(404, 'NOT_FOUND', `${method} ${path} is not mocked`)
  }

  private providerView(provider: MockModelProvider) {
    return { ...provider, available: provider.enabled && provider.credentialStatus !== 'MISSING' }
  }

  private modelView(model: MockModel) {
    const provider = this.modelProviders.find((candidate) => candidate.id === model.providerId)!
    return { ...model, available: model.enabled && this.providerView(provider).available }
  }

  /** Project Chat: members of an active project, and admins; the callable models only. */
  private answerChat(
    me: MockUser,
    projectId: string,
    resource: string,
    method: string,
    search: URLSearchParams,
    input: Record<string, unknown>,
    headers: Record<string, string>,
  ): Reply {
    const target = this.projects.find((candidate) => candidate.id === projectId)
    const isMember = this.isAdmin(me) || this.rolesOf(projectId, me.id).length > 0
    if (!target || target.status !== 'ACTIVE' || !isMember) return error(403, 'FORBIDDEN')
    const callable = [...this.models]
      .sort((left, right) => left.id.localeCompare(right.id))
      .filter((model) => this.modelView(model).available)

    if (resource === 'models' && method === 'GET') {
      return this.page(callable.map(({ id, displayName }) => ({ id, displayName })), search)
    }
    if (resource !== 'chat/messages' || method !== 'POST') return error(405, 'METHOD_NOT_ALLOWED')

    const accept = headers['accept'] ?? ''
    this.chatRequests.push({ projectId, accept, body: input })
    const { modelId, prompt } = input
    if (typeof modelId !== 'string' || !modelId.trim() || typeof prompt !== 'string' || !prompt.trim()) {
      return error(400, 'INVALID_REQUEST')
    }
    if (!this.models.some((model) => model.id === modelId)) return error(404, 'MODEL_NOT_FOUND', 'Model not found.')
    if (!callable.some((model) => model.id === modelId)) return error(409, 'MODEL_UNAVAILABLE', 'The model is not available.')

    const { text, ending } = this.chatAnswer
    if (!accept.includes('text/event-stream')) {
      return ending === 'timeout' ? error(504, 'MODEL_TIMEOUT', 'The model timed out.') : { status: 200, body: { text } }
    }
    const pieces = text.match(/\S+\s*/g) ?? []
    const deltas = pieces.map((piece) => `event: delta\ndata: ${JSON.stringify({ text: piece })}\n\n`).join('')
    const endings = {
      done: 'event: done\ndata: {}\n\n',
      timeout: `event: error\ndata: ${JSON.stringify({ code: 'MODEL_TIMEOUT', message: 'The model timed out.', requestId: 'mock-timeout' })}\n\n`,
      interrupted: '',
    }
    return { status: 200, eventStream: `: keep-alive\n\n${deltas}${endings[ending]}` }
  }

  private answerRegistry(me: MockUser, path: string, search: URLSearchParams): Reply {
    if (!this.isAdmin(me)) return error(403, 'FORBIDDEN')
    const byId = <T extends { id: string }>(items: T[]) => [...items].sort((left, right) => left.id.localeCompare(right.id))
    if (path === '/api/v1/model-providers') return this.page(byId(this.modelProviders).map((p) => this.providerView(p)), search)
    if (path === '/api/v1/models') {
      const providerId = search.get('providerId')
      if (providerId === '') return error(400, 'INVALID_REQUEST')
      const matching = byId(this.models).filter((model) => !providerId || model.providerId === providerId)
      return this.page(matching.map((model) => this.modelView(model)), search)
    }
    const providerMatch = path.match(/^\/api\/v1\/model-providers\/([^/]+)$/)
    if (providerMatch) {
      const provider = this.modelProviders.find((candidate) => candidate.id === decodeURIComponent(providerMatch[1]!))
      return provider ? { status: 200, body: this.providerView(provider) } : error(404, 'MODEL_PROVIDER_NOT_FOUND')
    }
    const modelMatch = path.match(/^\/api\/v1\/models\/([^/]+)$/)
    if (modelMatch) {
      const model = this.models.find((candidate) => candidate.id === decodeURIComponent(modelMatch[1]!))
      return model ? { status: 200, body: this.modelView(model) } : error(404, 'MODEL_NOT_FOUND')
    }
    return error(404, 'NOT_FOUND')
  }
}
