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

const OWNER_PERMISSIONS = [
  'VIEW_PROJECT',
  'MANAGE_PROJECT_METADATA',
  'MANAGE_PROJECT_MEMBERS',
  'VIEW_INCIDENT',
  'CREATE_INCIDENT',
  'VIEW_PROJECT_TOOLS',
  'VIEW_DOCUMENTS',
  'MANAGE_DOCUMENTS',
  'MANAGE_MCP_CONNECTIONS',
]
const ADMIN_PERMISSIONS = [
  'MANAGE_USERS_AND_ROLES',
  'MANAGE_PROJECTS',
  'MANAGE_MODEL_CONFIGURATION',
  'MANAGE_TOOL_INTEGRATIONS',
  'VIEW_TOOL_REGISTRY',
  ...OWNER_PERMISSIONS,
]
/** Permissions by project role, with their scope, as /me/permissions lists them. */
const ROLE_PERMISSIONS: Record<string, [string, string][]> = {
  PROJECT_OWNER: OWNER_PERMISSIONS.map((permission) => [permission, 'PROJECT']),
  ON_CALL_ENGINEER: [
    ['VIEW_PROJECT', 'PROJECT'],
    ['VIEW_INCIDENT', 'PROJECT'],
    ['CREATE_INCIDENT', 'PROJECT'],
    ['VIEW_PROJECT_TOOLS', 'PROJECT'],
    ['VIEW_DOCUMENTS', 'PROJECT'],
  ],
  STAKEHOLDER: [['VIEW_PROJECT', 'PROJECT'], ['VIEW_INCIDENT', 'SHARED']],
}
const INCIDENT_STATUSES = ['OPEN', 'INVESTIGATING', 'RESOLVED', 'CLOSED', 'CANCELLED']
const SEVERITIES = ['SEV1', 'SEV2', 'SEV3', 'SEV4']
const TRANSITIONS = [
  { name: 'START_INVESTIGATION', from: 'OPEN', to: 'INVESTIGATING', isReasonRequired: false },
  { name: 'CONFIRM_RESOLUTION', from: 'INVESTIGATING', to: 'RESOLVED', isReasonRequired: false },
  { name: 'REOPEN', from: 'RESOLVED', to: 'INVESTIGATING', isReasonRequired: true },
  { name: 'CLOSE', from: 'RESOLVED', to: 'CLOSED', isReasonRequired: false },
  { name: 'CANCEL', from: 'OPEN', to: 'CANCELLED', isReasonRequired: true },
  { name: 'CANCEL', from: 'INVESTIGATING', to: 'CANCELLED', isReasonRequired: true },
]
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

export type MockIncident = {
  id: string
  incidentNumber: string
  projectId: string
  title: string
  description: string
  severity: string
  status: string
  affectedServices: string[]
  symptoms: string | null
  occurredAt: string | null
  additionalContext: string | null
  createdBy: string
  investigatorId: string
  createdAt: string
  updatedAt: string
  version: number
  events: { id: string; version: number; eventType: string; actorId: string; previousStatus: string | null; newStatus: string | null; reason: string | null; createdAt: string }[]
}

export type MockKnowledgeBase = {
  id: string
  projectId: string
  name: string
  description: string | null
  enabled: boolean
  revision: number
}

export type MockDraft = {
  title: string
  description: string | null
  type: string
  tags: string[]
  body: string
  revision: number
  updatedBy: string
  updatedAt: string
}

export type MockDocument = {
  id: string
  projectId: string
  knowledgeBaseId: string
  enabled: boolean
  revision: number
  /** The draft, or what the next one starts from. */
  draft: MockDraft
  /** Publications, oldest first. */
  versions?: MockVersion[]
  /** Whether the draft holds unpublished changes. A document without versions always does. */
  hasDraft?: boolean
}

export type MockVersion = Omit<MockDraft, 'revision' | 'updatedBy' | 'updatedAt'> & {
  id: string
  versionNumber: number
  publishedBy: string
  publishedAt: string
}

export type MockInvestigationMessage = {
  id: string
  sequence: number
  role: 'USER' | 'ASSISTANT'
  content: string
  status: 'COMPLETE' | 'FAILED' | 'INTERRUPTED'
  modelId: string | null
  createdAt: string
}

export type MockInvestigationSession = {
  id: string
  incidentId: string
  isDefault: boolean
  title: string
  modelId: string
  createdBy: string
  createdAt: string
  updatedAt: string
  version: number
  messages: MockInvestigationMessage[]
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

/** A registered tool, as GET /api/v1/tools returns it. */
export type MockTool = {
  name: string
  description: string
  source: string
  riskLevel: string
  available: boolean
  inputSchema: Record<string, unknown>
  requiredPermissions: { permission: string; target: string }[]
}

/** One saved version of an MCP template's settings. */
export type MockMcpTemplateVersion = {
  versionNumber: number
  description: string | null
  transport: string
  defaultUrl: string | null
  authenticationType: string
  headers: { name: string; defaultValue: string | null; isSecret: boolean }[]
  createdBy: { id: string; displayName: string | null } | null
  createdAt: string
}

/** An MCP template with its versions, newest first. */
export type MockMcpTemplate = { id: string; name: string; enabled: boolean; versions: MockMcpTemplateVersion[] }

type MockMcpHeader = { name: string; value: string | null; isSecret: boolean }

/** A project's MCP connection as the API shows it, with the template it is pinned to. */
export type MockMcpConnection = {
  id: string
  projectId: string
  name: string
  description: string | null
  templateId: string
  templateName: string
  templateVersionNumber: number
  authenticationType: string
  url: string
  apiKeyHeaderName: string | null
  headers: MockMcpHeader[]
  enabled: boolean
  testResult: 'UNTESTED' | 'SUCCESS' | 'FAILED'
  testFailureDescription: string | null
  testedAt: string | null
  version: number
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
  /** What the next provider connection test reports; null makes the request fail with 500. */
  connectionOutcome: 'CONNECTED' | 'TIMEOUT' | 'UNREACHABLE' | 'AUTHENTICATION_FAILED' | 'PROVIDER_ERROR' | null =
    'CONNECTED'
  /** Model names the providers list when a connection test connects. */
  readonly listedModelNames = new Set<string>()
  connectionTestCount = 0
  readonly models: MockModel[] = []
  /** The tool registry. Read-only; an unavailable tool shows only in the global catalog. */
  readonly tools: MockTool[] = []
  readonly mcpTemplates: MockMcpTemplate[] = []
  readonly mcpConnections: MockMcpConnection[] = []
  /** Why the next MCP connection tests fail; null makes them pass. */
  mcpTestFailure: string | null = null
  chatAnswer: MockChatAnswer = { text: 'Requests are back to their usual speed.', ending: 'done' }
  readonly chatRequests: MockChatRequest[] = []
  readonly incidents: MockIncident[] = []
  readonly knowledgeBases: MockKnowledgeBase[] = []
  readonly documents: MockDocument[] = []
  readonly investigationSessions: MockInvestigationSession[] = []
  /** Every investigation Send, in order, as the browser sent it. */
  readonly investigationSends: Record<string, unknown>[] = []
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

  /** An enabled template at version 1, as a migration or an admin would create it. */
  addMcpTemplate(name: string, settings: Partial<MockMcpTemplateVersion>, createdBy: MockMcpTemplateVersion['createdBy'] = null) {
    const template: MockMcpTemplate = { id: crypto.randomUUID(), name, enabled: true, versions: [] }
    this.addMcpTemplateVersion(template, settings, createdBy)
    this.mcpTemplates.push(template)
    return template
  }

  private addMcpTemplateVersion(
    template: MockMcpTemplate,
    settings: Partial<MockMcpTemplateVersion>,
    createdBy: MockMcpTemplateVersion['createdBy'],
  ) {
    template.versions.unshift({
      description: settings.description ?? null,
      transport: 'STREAMABLE_HTTP',
      defaultUrl: settings.defaultUrl ?? null,
      authenticationType: settings.authenticationType ?? 'NONE',
      headers: settings.headers ?? [],
      versionNumber: template.versions.length + 1,
      createdBy,
      createdAt: new Date().toISOString(),
    })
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
      (url) => /^\/(api|logout)/.test(url.pathname),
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
      // The real backend answers 303 to the identity provider, which returns to /signed-out.
      // Skip the provider and send the browser straight to the React page.
      return route.fulfill({ status: 303, headers: { Location: '/signed-out' } })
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
        for (const [permission, scope] of ROLE_PERMISSIONS[role] ?? []) {
          const existing = permissions.find((grant) => grant.permission === permission && grant.projectId === value.id)
          if (!existing) permissions.push({ permission, scope, projectId: value.id })
          else if (scope === 'PROJECT') existing.scope = 'PROJECT'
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
    const testMatch = path.match(/^\/api\/v1\/model-providers\/([^/]+)\/connection-tests$/)
    if (testMatch && method === 'POST') return this.answerConnectionTest(me, decodeURIComponent(testMatch[1]!))

    const sessionMatch = path.match(
      /^\/api\/v1\/projects\/([^/]+)\/incidents\/([^/]+)\/investigation-sessions(?:\/([^/]+))?(\/messages)?$/,
    )
    if (sessionMatch) {
      const [, projectId, incidentId, sessionId, messages] = sessionMatch
      const accept = headers['accept'] ?? ''
      return this.answerInvestigation(me, projectId!, incidentId!, sessionId ?? null, Boolean(messages), method, search, input, accept)
    }

    const knowledgeMatch = path.match(/^\/api\/v1\/projects\/([^/]+)\/(knowledge-bases|documents)(?:\/([^/]+)(\/draft)?)?$/)
    const versionMatch = path.match(/^\/api\/v1\/projects\/([^/]+)\/documents\/([^/]+)\/versions(?:\/([^/]+)(\/rollback)?)?$/)

    if (knowledgeMatch || versionMatch) {
      const projectId = (knowledgeMatch ?? versionMatch)![1]!
      const isRead = method === 'GET' && !knowledgeMatch?.[4]

      if (!this.can(me, isRead ? 'VIEW_DOCUMENTS' : 'MANAGE_DOCUMENTS', projectId)) return error(403, 'FORBIDDEN')
    }

    if (versionMatch) {
      const [, projectId, id, versionId] = versionMatch
      return this.answerVersions(me, projectId!, id!, versionId, method, search, input)
    }
    if (knowledgeMatch) {
      const [, projectId, collection, id, draft] = knowledgeMatch

      if (collection === 'knowledge-bases') return this.answerKnowledgeBases(me, projectId!, id, method, search, input)
      return this.answerDocuments(me, projectId!, id, draft !== undefined, method, search, input)
    }

    const incidentMatch = path.match(/^\/api\/v1\/projects\/([^/]+)\/incidents(?:\/([^/]+)(\/status|\/timeline)?)?$/)
    if (incidentMatch) return this.answerIncidents(me, incidentMatch[1]!, incidentMatch[2], incidentMatch[3], method, search, input)

    if (path === '/api/v1/tools' && method === 'GET') {
      if (!this.can(me, 'VIEW_TOOL_REGISTRY', null)) return error(403, 'FORBIDDEN')
      return this.page(this.toolsByName(), search)
    }
    const templateMatch = path.match(/^\/api\/v1\/mcp-templates(?:\/([^/]+)(\/enabled|\/versions)?)?$/)
    if (templateMatch) return this.answerMcpTemplates(me, templateMatch[1], templateMatch[2], method, search, input)
    const connectionMatch = path.match(
      /^\/api\/v1\/projects\/([^/]+)\/(mcp-templates|mcp-connections)(?:\/([^/]+)(\/enabled|\/test|\/upgrade)?)?$/,
    )

    if (connectionMatch) {
      const [, projectId, collection, id, action] = connectionMatch

      if (!this.can(me, 'MANAGE_MCP_CONNECTIONS', projectId!)) return error(403, 'FORBIDDEN')

      if (collection === 'mcp-templates') return this.page(this.availableMcpTemplates(), search)
      return this.answerMcpConnections(projectId!, id, action, method, search, input)
    }
    const toolsMatch = path.match(/^\/api\/v1\/projects\/([^/]+)\/tools$/)
    if (toolsMatch && method === 'GET') return this.answerProjectTools(me, toolsMatch[1]!, search)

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

  /** What one user may do with a project's incidents, by spec 008's rules. */
  private incidentAccess(me: MockUser, projectId: string) {
    const target = this.projects.find((candidate) => candidate.id === projectId)
    const roles = target?.status === 'ACTIVE' ? this.rolesOf(projectId, me.id) : []
    const isAdmin = this.isAdmin(me)
    const readsAll = isAdmin || roles.includes('PROJECT_OWNER') || roles.includes('ON_CALL_ENGINEER')
    return {
      target,
      readsAll,
      readsShared: roles.includes('STAKEHOLDER'),
      canCreate: target?.status === 'ACTIVE' && readsAll,
      canManage: (incident: MockIncident) =>
        target?.status === 'ACTIVE' && (isAdmin || roles.includes('PROJECT_OWNER') || (roles.includes('ON_CALL_ENGINEER') && incident.investigatorId === me.id)),
      /** Spec 009: admins and owners read every conversation, an on-call engineer their own. */
      canViewHistory: (incident: MockIncident) =>
        (target?.status === 'DISABLED' && isAdmin) ||
        (target?.status === 'ACTIVE' && (isAdmin || roles.includes('PROJECT_OWNER') || (roles.includes('ON_CALL_ENGINEER') && incident.investigatorId === me.id))),
      /** Only the assigned investigator sends, in OPEN or INVESTIGATING. */
      canSend: (incident: MockIncident) =>
        target?.status === 'ACTIVE' && incident.investigatorId === me.id && readsAll && ['OPEN', 'INVESTIGATING'].includes(incident.status),
    }
  }

  private person(id: string) {
    return { id, displayName: this.users.find((candidate) => candidate.id === id)?.displayName ?? null }
  }

  private incidentView(me: MockUser, incident: MockIncident, canManage: boolean) {
    const { events: _events, createdBy, investigatorId, ...rest } = incident
    const access = this.incidentAccess(me, incident.projectId)
    const editable = incident.status === 'OPEN' || incident.status === 'INVESTIGATING'
    return {
      ...rest,
      createdBy: this.person(createdBy),
      investigator: this.person(investigatorId),
      actions: {
        canEditDetails: canManage && editable,
        transitions: canManage
          ? TRANSITIONS.filter((transition) => transition.from === incident.status).map(({ name, to, isReasonRequired }) => ({
              name,
              targetStatus: to,
              isReasonRequired,
              blockedBy: null,
            }))
          : [],
        canViewInvestigationHistory: access.canViewHistory(incident),
        canSendInvestigationMessage: access.canSend(incident),
      },
    }
  }

  private answerIncidents(
    me: MockUser,
    projectId: string,
    incidentId: string | undefined,
    action: string | undefined,
    method: string,
    search: URLSearchParams,
    input: Record<string, unknown>,
  ): Reply {
    const access = this.incidentAccess(me, projectId)
    if (!access.target || !(access.readsAll || access.readsShared)) return error(403, 'FORBIDDEN', 'The request was refused.')

    if (!incidentId && method === 'GET') {
      if (!access.readsAll) return this.page([], search)
      const query = search.get('query')?.trim().toLowerCase()
      const found = this.incidents
        .filter((incident) => incident.projectId === projectId)
        .filter((incident) => !query || incident.incidentNumber.toLowerCase() === query || incident.title.toLowerCase().includes(query))
        .filter((incident) => !search.get('status') || incident.status === search.get('status'))
        .filter((incident) => !search.get('severity') || incident.severity === search.get('severity'))
        .filter((incident) => !search.get('investigatorId') || incident.investigatorId === search.get('investigatorId'))
        .sort((left, right) => right.createdAt.localeCompare(left.createdAt))
      return this.page(
        found.map((incident) => {
          const view = this.incidentView(me, incident, false)
          return { id: view.id, incidentNumber: view.incidentNumber, title: view.title, severity: view.severity, status: view.status, investigator: view.investigator, createdAt: view.createdAt, updatedAt: view.updatedAt }
        }),
        search,
      )
    }
    if (!incidentId && method === 'POST') {
      if (!access.canCreate) return error(403, 'FORBIDDEN', 'The request was refused.')
      const title = typeof input.title === 'string' ? input.title.trim() : ''
      const description = typeof input.description === 'string' ? input.description.trim() : ''
      if (!title || !description || !SEVERITIES.includes(String(input.severity))) {
        return error(400, 'INVALID_REQUEST', 'title, description and severity are required.')
      }
      const now = new Date(Date.now() + this.incidents.length).toISOString()
      const id = uuid('incident')
      const created: MockIncident = {
        id,
        incidentNumber: `INC-0000-0000-${id.slice(-4).toUpperCase()}`,
        projectId,
        title,
        description,
        severity: String(input.severity),
        status: 'OPEN',
        affectedServices: (input.affectedServices as string[]) ?? [],
        symptoms: (input.symptoms as string | null) ?? null,
        occurredAt: (input.occurredAt as string | null) ?? null,
        additionalContext: (input.additionalContext as string | null) ?? null,
        createdBy: me.id,
        investigatorId: me.id,
        createdAt: now,
        updatedAt: now,
        version: 1,
        events: [{ id: uuid('event'), version: 1, eventType: 'CREATED', actorId: me.id, previousStatus: null, newStatus: 'OPEN', reason: null, createdAt: now }],
      }
      this.incidents.push(created)
      return { status: 201, body: this.incidentView(me, created, true) }
    }

    const incident = this.incidents.find((candidate) => candidate.id === incidentId && candidate.projectId === projectId)
    if (!access.readsAll) return error(403, 'FORBIDDEN', 'The request was refused.')
    if (!incident) return error(404, 'INCIDENT_NOT_FOUND', 'Incident not found.')
    const canManage = access.canManage(incident)

    if (!action && method === 'GET') return { status: 200, body: this.incidentView(me, incident, canManage) }
    if (action === '/timeline' && method === 'GET') {
      return this.page(
        incident.events.map(({ actorId, ...event }) => ({ ...event, actor: this.person(actorId) })),
        search,
      )
    }
    if (method !== 'PATCH') return error(405, 'METHOD_NOT_ALLOWED')
    if (!canManage) return error(403, 'FORBIDDEN', 'The request was refused.')
    if (input.version !== incident.version) {
      return error(409, 'INCIDENT_VERSION_CONFLICT', 'Someone else changed this incident. Reload it and try again.')
    }
    const now = new Date().toISOString()
    if (!action) {
      if (incident.status !== 'OPEN' && incident.status !== 'INVESTIGATING') {
        return error(409, 'INCIDENT_NOT_EDITABLE', 'Details can be changed only while the incident is open or under investigation.')
      }
      for (const field of ['title', 'description', 'severity', 'affectedServices', 'symptoms', 'occurredAt', 'additionalContext'] as const) {
        if (field in input) Object.assign(incident, { [field]: input[field] })
      }
      incident.version += 1
      incident.updatedAt = now
      incident.events.push({ id: uuid('event'), version: incident.version, eventType: 'DETAILS_UPDATED', actorId: me.id, previousStatus: null, newStatus: null, reason: null, createdAt: now })
      return { status: 200, body: this.incidentView(me, incident, canManage) }
    }
    if (!INCIDENT_STATUSES.includes(String(input.status))) return error(400, 'INVALID_REQUEST')
    const transition = TRANSITIONS.find((candidate) => candidate.from === incident.status && candidate.to === input.status)
    if (!transition) return error(409, 'INCIDENT_TRANSITION_NOT_ALLOWED', 'The incident cannot move to this status from its current one.')
    const reason = typeof input.reason === 'string' && input.reason.trim() ? input.reason.trim() : null
    if (transition.isReasonRequired && !reason) return error(400, 'REASON_REQUIRED', 'Give a reason for this change.')
    incident.status = transition.to
    incident.version += 1
    incident.updatedAt = now
    incident.events.push({ id: uuid('event'), version: incident.version, eventType: 'STATUS_CHANGED', actorId: me.id, previousStatus: transition.from, newStatus: transition.to, reason, createdAt: now })
    return { status: 200, body: this.incidentView(me, incident, canManage) }
  }

  private answerConnectionTest(me: MockUser, providerId: string): Reply {
    if (!this.isAdmin(me)) return error(403, 'FORBIDDEN')
    const provider = this.modelProviders.find((candidate) => candidate.id === providerId)
    if (!provider) return error(404, 'MODEL_PROVIDER_NOT_FOUND', 'Model provider not found.')
    if (!this.providerView(provider).available) {
      return error(409, 'MODEL_PROVIDER_UNAVAILABLE', 'The model provider is disabled or missing its key.')
    }
    if (this.connectionOutcome === null) return error(500, 'INTERNAL_ERROR', 'Something went wrong.')

    this.connectionTestCount += 1
    const isConnected = this.connectionOutcome === 'CONNECTED'
    const models = this.models
      .filter((model) => model.providerId === providerId)
      .sort((left, right) => left.id.localeCompare(right.id))
      .map((model) => ({ modelId: model.id, listed: isConnected ? this.listedModelNames.has(model.name) : null }))
    const body = { providerId, outcome: this.connectionOutcome, checkedAt: new Date().toISOString(), durationMs: isConnected ? 182 : 10000, models }
    return { status: 200, body }
  }

  private providerView(provider: MockModelProvider) {
    return { ...provider, available: provider.enabled && provider.credentialStatus !== 'MISSING' }
  }

  private modelView(model: MockModel) {
    const provider = this.modelProviders.find((candidate) => candidate.id === model.providerId)!
    return { ...model, available: model.enabled && this.providerView(provider).available }
  }

  private toolsByName() {
    return [...this.tools].sort((left, right) => left.name.localeCompare(right.name))
  }

  /** Global MCP templates (spec 015): admins only. The real backend also checks the settings. */
  private answerMcpTemplates(
    me: MockUser,
    templateId: string | undefined,
    action: string | undefined,
    method: string,
    search: URLSearchParams,
    input: Record<string, unknown>,
  ): Reply {
    if (!this.can(me, 'MANAGE_TOOL_INTEGRATIONS', null)) return error(403, 'FORBIDDEN')
    const author = { id: me.id, displayName: me.displayName }
    const settings = input as Partial<MockMcpTemplateVersion>
    const view = ({ versions, ...template }: MockMcpTemplate) => ({
      ...template,
      createdAt: versions.at(-1)!.createdAt,
      updatedAt: versions[0]!.createdAt,
      latestVersion: versions[0]!,
    })

    if (!templateId) {
      if (method === 'POST') return { status: 201, body: view(this.addMcpTemplate(String(input.name), settings, author)) }
      const templates = [...this.mcpTemplates].sort((left, right) => left.name.localeCompare(right.name)).map(view)
      return this.page(templates.map(({ latestVersion, ...template }) => ({ ...latestVersion, ...template })), search)
    }

    const template = this.mcpTemplates.find((candidate) => candidate.id === templateId)
    if (!template) return error(404, 'MCP_TEMPLATE_NOT_FOUND')
    if (action === '/versions') return this.page(template.versions, search)
    if (action === '/enabled' && method === 'PATCH') template.enabled = input.enabled === true
    if (!action && method === 'DELETE') {
      this.mcpTemplates.splice(this.mcpTemplates.indexOf(template), 1)
      return { status: 204 }
    }
    if (!action && method === 'PUT') {
      if (input.versionNumber !== template.versions[0]!.versionNumber) return error(409, 'MCP_TEMPLATE_VERSION_CONFLICT')
      template.name = String(input.name)
      this.addMcpTemplateVersion(template, settings, author)
    }
    return { status: 200, body: view(template) }
  }

  private availableMcpTemplates() {
    return this.mcpTemplates
      .filter((template) => template.enabled)
      .map(({ versions, ...template }) => ({
        ...template,
        createdAt: versions.at(-1)!.createdAt,
        updatedAt: versions[0]!.createdAt,
        latestVersion: versions[0]!,
      }))
  }

  /** A project's MCP connections (spec 015). The real backend also checks the settings and keeps the secrets. */
  private answerMcpConnections(
    projectId: string,
    connectionId: string | undefined,
    action: string | undefined,
    method: string,
    search: URLSearchParams,
    input: Record<string, unknown>,
  ): Reply {
    const latestOf = (templateId: string) =>
      this.availableMcpTemplates().find((candidate) => candidate.id === templateId)?.latestVersion
    const view = (connection: MockMcpConnection) => {
      const latest = latestOf(connection.templateId)?.versionNumber ?? 0
      return { ...connection, availableVersionNumber: latest > connection.templateVersionNumber ? latest : null }
    }
    const settings = () => ({
      url: String(input.url),
      apiKeyHeaderName: (input.apiKeyHeaderName as string | null) ?? null,
      headers: (input.headers as MockMcpHeader[]).map((header) => (header.isSecret ? { ...header, value: null } : header)),
    })
    const untested = { enabled: false, testResult: 'UNTESTED' as const, testFailureDescription: null, testedAt: null }

    if (!connectionId) {
      if (method === 'POST') {
        const template = this.mcpTemplates.find((candidate) => candidate.id === input.templateId)
        const latest = latestOf(String(input.templateId))

        if (!template || latest?.versionNumber !== input.templateVersionNumber) return error(409, 'MCP_TEMPLATE_VERSION_UNAVAILABLE')
        const created: MockMcpConnection = {
          id: crypto.randomUUID(),
          projectId,
          name: String(input.name),
          description: (input.description as string | null) ?? null,
          templateId: template.id,
          templateName: template.name,
          templateVersionNumber: latest!.versionNumber,
          authenticationType: latest!.authenticationType,
          ...settings(),
          ...untested,
          version: 1,
        }
        this.mcpConnections.push(created)
        return { status: 201, body: view(created) }
      }
      const connections = this.mcpConnections.filter((candidate) => candidate.projectId === projectId)
      return this.page(connections.sort((left, right) => left.name.localeCompare(right.name)).map(view), search)
    }

    const connection = this.mcpConnections.find((candidate) => candidate.id === connectionId && candidate.projectId === projectId)

    if (!connection) return error(404, 'MCP_CONNECTION_NOT_FOUND')

    if (action === '/enabled' && method === 'PATCH') {
      if (input.enabled === true && connection.testResult !== 'SUCCESS') return error(409, 'MCP_CONNECTION_NOT_TESTED')
      connection.enabled = input.enabled === true
    }

    if (action === '/test' && method === 'POST') {
      connection.testResult = this.mcpTestFailure ? 'FAILED' : 'SUCCESS'
      connection.testFailureDescription = this.mcpTestFailure
      connection.testedAt = new Date().toISOString()
    }

    if (action === '/upgrade') {
      const latest = latestOf(connection.templateId)

      if (!latest || latest.versionNumber <= connection.templateVersionNumber) return error(409, 'MCP_TEMPLATE_VERSION_UNAVAILABLE')

      if (method === 'GET') {
        const known = new Set(connection.headers.map((header) => header.name))
        const added = latest.headers.filter((header) => !known.has(header.name))
        return {
          status: 200,
          body: {
            version: connection.version,
            templateVersionNumber: latest.versionNumber,
            templateDescription: latest.description,
            url: connection.url,
            authenticationType: latest.authenticationType,
            isCredentialEntryRequired: latest.authenticationType !== connection.authenticationType,
            apiKeyHeaderName: connection.apiKeyHeaderName,
            headers: [
              ...connection.headers.map((header) => ({ ...header, hasStoredValue: header.isSecret })),
              ...added.map(({ name, defaultValue, isSecret }) => ({ name, value: defaultValue, isSecret, hasStoredValue: false })),
            ],
          },
        }
      }

      if (this.mcpTestFailure) return error(422, 'MCP_UPGRADE_TEST_FAILED', 'The upgrade was not saved.')
      Object.assign(connection, settings(), {
        templateVersionNumber: latest.versionNumber,
        authenticationType: latest.authenticationType,
        testResult: 'SUCCESS',
        testFailureDescription: null,
        testedAt: new Date().toISOString(),
        version: connection.version + 1,
      })
    }

    if (!action && method === 'DELETE') {
      this.mcpConnections.splice(this.mcpConnections.indexOf(connection), 1)
      return { status: 204 }
    }

    if (!action && method === 'PUT') {
      if (input.version !== connection.version) return error(409, 'MCP_CONNECTION_VERSION_CONFLICT')
      const saved = settings()
      const isChanged =
        input.credentials !== null ||
        saved.url !== connection.url ||
        JSON.stringify(saved.headers) !== JSON.stringify(connection.headers)
      Object.assign(connection, saved, isChanged ? untested : {}, {
        name: String(input.name),
        description: input.description,
        version: connection.version + 1,
      })
    }
    return { status: 200, body: view(connection) }
  }

  /** Owners and on-call engineers of an active project, and admins of any project. */
  private answerProjectTools(me: MockUser, projectId: string, search: URLSearchParams): Reply {
    const target = this.projects.find((candidate) => candidate.id === projectId)
    if (!target) return this.isAdmin(me) ? error(404, 'PROJECT_NOT_FOUND') : error(403, 'FORBIDDEN')
    const isAllowed = this.isAdmin(me) || (target.status === 'ACTIVE' && this.can(me, 'VIEW_PROJECT_TOOLS', projectId))
    if (!isAllowed) return error(403, 'FORBIDDEN')
    return this.page(this.toolsByName().filter((tool) => tool.available), search)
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

  /** Investigation chat (spec 009): the default session, its messages, and sends. */
  private answerInvestigation(
    me: MockUser,
    projectId: string,
    incidentId: string,
    sessionId: string | null,
    isMessages: boolean,
    method: string,
    search: URLSearchParams,
    input: Record<string, unknown>,
    accept: string,
  ): Reply {
    const access = this.incidentAccess(me, projectId)
    if (!access.target || !access.readsAll) return error(403, 'FORBIDDEN', 'The request was refused.')
    const incident = this.incidents.find((candidate) => candidate.id === incidentId && candidate.projectId === projectId)
    if (!incident) return error(404, 'INCIDENT_NOT_FOUND', 'Incident not found.')
    const ofIncident = this.investigationSessions.filter((candidate) => candidate.incidentId === incidentId)
    const defaultSession = ofIncident.find((candidate) => candidate.isDefault)
    const stored = sessionId === 'default' ? defaultSession : ofIncident.find((candidate) => candidate.id === sessionId)
    const notFound = error(404, 'INVESTIGATION_SESSION_NOT_FOUND', 'Investigation session not found.')

    if (method === 'GET') {
      if (!access.canViewHistory(incident)) return error(403, 'FORBIDDEN', 'The request was refused.')
      if (sessionId === null) {
        const newestFirst = [...ofIncident].sort((left, right) => right.createdAt.localeCompare(left.createdAt))
        return this.page(newestFirst.map((candidate) => this.sessionView(candidate)), search)
      }
      if (sessionId === 'default' && !isMessages) return stored ? { status: 200, body: this.sessionView(stored) } : { status: 204 }
      if (!stored) return notFound
      return isMessages ? this.page([...stored.messages].reverse(), search) : { status: 200, body: this.sessionView(stored) }
    }
    if (!isMessages && (method === 'POST' || method === 'PATCH')) {
      return this.answerSessionChange(me, incident, sessionId, stored, defaultSession, method, input)
    }
    if (method !== 'POST' || !isMessages) return error(405, 'METHOD_NOT_ALLOWED')

    this.investigationSends.push(input)
    if (!access.canSend(incident)) {
      return incident.investigatorId === me.id
        ? error(409, 'INVESTIGATION_NOT_ACTIVE', 'Messages can be sent only while the incident is open or being investigated.')
        : error(403, 'FORBIDDEN', 'The request was refused.')
    }
    const prompt = input.prompt
    if (typeof prompt !== 'string' || !prompt.trim()) return error(400, 'INVALID_REQUEST', 'prompt is required.')
    const now = new Date().toISOString()

    let session = stored
    if (sessionId === null) return error(405, 'METHOD_NOT_ALLOWED')
    if (sessionId === 'default') {
      if (input.incidentVersion !== incident.version) {
        return error(409, 'INCIDENT_VERSION_CONFLICT', 'Someone else changed this incident. Reload it and try again.')
      }
      if (defaultSession) return error(409, 'DEFAULT_SESSION_EXISTS', 'The incident already has a conversation.')
      const modelId = input.modelId
      if (typeof modelId !== 'string' || !this.models.some((model) => model.id === modelId)) {
        return error(404, 'MODEL_NOT_FOUND', 'Model not found.')
      }
      if (incident.status === 'OPEN') {
        incident.status = 'INVESTIGATING'
        incident.version += 1
        incident.updatedAt = now
        incident.events.push({ id: uuid('event'), version: incident.version, eventType: 'STATUS_CHANGED', actorId: me.id, previousStatus: 'OPEN', newStatus: 'INVESTIGATING', reason: null, createdAt: now })
      }
      session = { id: uuid('session'), incidentId, isDefault: true, title: 'Investigation', modelId, createdBy: me.id, createdAt: now, updatedAt: now, version: 1, messages: [] }
      this.investigationSessions.push(session)
    } else {
      if (!session) return notFound
      if (incident.status !== 'INVESTIGATING') return error(409, 'INVESTIGATION_NOT_ACTIVE', 'The investigation is not active.')
      if (input.version !== session.version) return error(409, 'INVESTIGATION_SESSION_VERSION_CONFLICT', 'The conversation changed.')
      session.version += 1
      session.updatedAt = now
    }

    const next = session!.messages.length + 1
    const { text, ending } = this.chatAnswer
    const isStream = accept.includes('text/event-stream')
    // A stream keeps what it sent before a timeout or an interruption; a whole reply keeps nothing.
    const status = ending === 'timeout' ? 'FAILED' : ending === 'interrupted' && isStream ? 'INTERRUPTED' : 'COMPLETE'
    const reply: MockInvestigationMessage = {
      id: uuid('message'),
      sequence: next + 1,
      role: 'ASSISTANT',
      content: status === 'COMPLETE' || isStream ? text : '',
      status,
      modelId: session!.modelId,
      createdAt: now,
    }
    session!.messages.push({ id: uuid('message'), sequence: next, role: 'USER', content: prompt, status: 'COMPLETE', modelId: null, createdAt: now }, reply)

    if (!isStream) return status === 'FAILED' ? error(504, 'MODEL_TIMEOUT', 'The model timed out.') : { status: 200, body: reply }
    const pieces = text.match(/\S+\s*/g) ?? []
    const deltas = pieces.map((piece) => `event: delta\ndata: ${JSON.stringify({ text: piece })}\n\n`).join('')
    const endings = {
      done: 'event: done\ndata: {}\n\n',
      timeout: `event: error\ndata: ${JSON.stringify({ code: 'MODEL_TIMEOUT', message: 'The model timed out.', requestId: 'mock-timeout' })}\n\n`,
      interrupted: '',
    }
    return { status: 200, eventStream: `: keep-alive\n\n${deltas}${endings[ending]}` }
  }

  /** Session management (spec 010): New Chat, rename and model change, for the investigator while investigating. */
  private answerSessionChange(
    me: MockUser,
    incident: MockIncident,
    sessionId: string | null,
    stored: MockInvestigationSession | undefined,
    defaultSession: MockInvestigationSession | undefined,
    method: string,
    input: Record<string, unknown>,
  ): Reply {
    const access = this.incidentAccess(me, incident.projectId)
    if (!access.canSend(incident)) return error(403, 'FORBIDDEN', 'The request was refused.')
    if (incident.status !== 'INVESTIGATING') return error(409, 'INVESTIGATION_NOT_ACTIVE', 'The investigation is not active.')
    const callable = (modelId: unknown): Reply | null => {
      const model = this.models.find((candidate) => candidate.id === modelId)
      if (!model) return error(404, 'MODEL_NOT_FOUND', 'Model not found.')
      return this.modelView(model).available ? null : error(409, 'MODEL_UNAVAILABLE', 'The model is not available.')
    }
    const now = new Date().toISOString()

    if (method === 'POST' && sessionId === null) {
      const refused = callable(input.modelId)
      if (refused) return refused
      const title = typeof input.title === 'string' && input.title.trim() ? input.title.trim() : 'New Chat'
      const created: MockInvestigationSession = {
        id: uuid('session'),
        incidentId: incident.id,
        isDefault: !defaultSession,
        title,
        modelId: String(input.modelId),
        createdBy: me.id,
        createdAt: now,
        updatedAt: now,
        version: 1,
        messages: [],
      }
      this.investigationSessions.push(created)
      return { status: 201, body: this.sessionView(created) }
    }
    if (method !== 'PATCH' || !stored) return error(404, 'INVESTIGATION_SESSION_NOT_FOUND', 'Investigation session not found.')
    if (input.version !== stored.version) return error(409, 'INVESTIGATION_SESSION_VERSION_CONFLICT', 'The conversation changed.')
    if (typeof input.title === 'string') {
      stored.title = input.title.trim()
    } else {
      const refused = callable(input.modelId)
      if (refused) return refused
      stored.modelId = String(input.modelId)
    }
    stored.version += 1
    stored.updatedAt = now
    return { status: 200, body: this.sessionView(stored) }
  }

  private sessionView(session: MockInvestigationSession) {
    const { messages: _messages, createdBy, ...rest } = session
    const model = this.models.find((candidate) => candidate.id === session.modelId)
    return {
      ...rest,
      modelAvailable: model ? this.modelView(model).available : false,
      createdBy: this.person(createdBy),
    }
  }

  private knowledgeBaseView(me: MockUser, base: MockKnowledgeBase) {
    const documents = this.visibleDocuments(me, base.projectId)
    return { ...base, documentCount: documents.filter((document) => document.knowledgeBaseId === base.id).length }
  }

  /** Readers do not see documents that were never published. */
  private visibleDocuments(me: MockUser, projectId: string) {
    const canManage = this.can(me, 'MANAGE_DOCUMENTS', projectId)
    return this.documents.filter((document) => document.projectId === projectId && (canManage || document.versions?.length))
  }

  private answerKnowledgeBases(
    me: MockUser,
    projectId: string,
    id: string | undefined,
    method: string,
    search: URLSearchParams,
    input: Record<string, unknown>,
  ): Reply {
    const bases = this.knowledgeBases.filter((base) => base.projectId === projectId)
    const isNameTaken = bases.some(
      (base) => base.id !== id && base.name.toLowerCase() === String(input.name ?? '').toLowerCase(),
    )
    if (!id) {
      if (method === 'GET') {
        const byName = bases.sort((left, right) => left.name.localeCompare(right.name))
        return this.page(byName.map((base) => this.knowledgeBaseView(me, base)), search)
      }
      if (isNameTaken) return error(409, 'KNOWLEDGE_BASE_NAME_ALREADY_EXISTS', 'Another knowledge base has this name.')
      const created: MockKnowledgeBase = {
        id: uuid('base'),
        projectId,
        name: String(input.name),
        description: (input.description as string | null) ?? null,
        enabled: input.enabled !== false,
        revision: 1,
      }
      this.knowledgeBases.push(created)
      return { status: 201, body: this.knowledgeBaseView(me, created) }
    }

    const base = bases.find((candidate) => candidate.id === id)
    if (!base) return error(404, 'KNOWLEDGE_BASE_NOT_FOUND')
    if (method === 'DELETE') {
      this.knowledgeBases.splice(this.knowledgeBases.indexOf(base), 1)
      const kept = this.documents.filter((document) => document.knowledgeBaseId !== id)
      this.documents.splice(0, this.documents.length, ...kept)
      return { status: 204 }
    }
    if (method === 'PATCH') {
      if (input.revision !== base.revision) return error(409, 'KNOWLEDGE_BASE_REVISION_CONFLICT', 'The knowledge base changed.')
      if (isNameTaken) return error(409, 'KNOWLEDGE_BASE_NAME_ALREADY_EXISTS', 'Another knowledge base has this name.')
      Object.assign(base, input, { revision: base.revision + 1 })
    }
    return { status: 200, body: this.knowledgeBaseView(me, base) }
  }

  private documentView(me: MockUser, { draft, versions = [], hasDraft, ...document }: MockDocument) {
    const current = versions.at(-1)
    const { title, description, type, tags, body } = current ?? draft
    return {
      ...document,
      status: current ? 'PUBLISHED' : 'DRAFT',
      currentVersionId: current?.id ?? null,
      versionNumber: current?.versionNumber ?? null,
      hasDraft: this.can(me, 'MANAGE_DOCUMENTS', document.projectId) ? !current || Boolean(hasDraft) : null,
      title,
      description,
      type,
      tags,
      body,
      updatedBy: this.person(current?.publishedBy ?? draft.updatedBy),
      updatedAt: current?.publishedAt ?? draft.updatedAt,
    }
  }

  private answerVersions(
    me: MockUser,
    projectId: string,
    documentId: string,
    versionId: string | undefined,
    method: string,
    search: URLSearchParams,
    input: Record<string, unknown>,
  ): Reply {
    const document = this.visibleDocuments(me, projectId).find(({ id }) => id === documentId)

    if (!document) return error(404, 'DOCUMENT_NOT_FOUND')
    const versions = (document.versions ??= [])
    const view = (version: MockVersion) => ({ ...version, publishedBy: this.person(version.publishedBy) })

    if (method === 'GET' && !versionId) return this.page([...versions].reverse().map(view), search)

    const earlier = versions.find(({ id }) => id === versionId)

    if (versionId && !earlier) return error(404, 'DOCUMENT_VERSION_NOT_FOUND')

    if (method === 'GET') return { status: 200, body: view(earlier!) }

    const hasDraft = versions.length === 0 || Boolean(document.hasDraft)

    if (earlier && hasDraft) return error(409, 'DOCUMENT_DRAFT_EXISTS', 'This document has unpublished changes.')

    if (earlier && input.revision !== document.revision) return error(409, 'DOCUMENT_REVISION_CONFLICT', 'The document changed.')

    if (!earlier && (!hasDraft || input.revision !== document.draft.revision)) {
      return error(409, 'DOCUMENT_DRAFT_REVISION_CONFLICT', 'Someone else saved this draft.')
    }
    const { title, description, type, tags, body } = earlier ?? document.draft
    const now = new Date().toISOString()
    const published: MockVersion = {
      id: uuid('version'),
      versionNumber: versions.length + 1,
      title,
      description,
      type,
      tags,
      body,
      publishedBy: me.id,
      publishedAt: now,
    }
    versions.push(published)
    const revision = document.draft.revision + (earlier ? 1 : 0)
    document.draft = { title, description, type, tags, body, revision, updatedBy: me.id, updatedAt: now }
    document.hasDraft = false
    document.revision += 1
    return { status: 201, body: view(published) }
  }

  private answerDocuments(
    me: MockUser,
    projectId: string,
    id: string | undefined,
    isDraft: boolean,
    method: string,
    search: URLSearchParams,
    input: Record<string, unknown>,
  ): Reply {
    const documents = this.visibleDocuments(me, projectId)
    const content = (revision: number): MockDraft => ({
      title: String(input.title),
      description: (input.description as string | null) ?? null,
      type: String(input.type),
      tags: (input.tags as string[]) ?? [],
      body: String(input.body),
      revision,
      updatedBy: me.id,
      updatedAt: new Date().toISOString(),
    })
    const isTitleTaken = (knowledgeBaseId: unknown, title: string) =>
      documents.some(
        (other) =>
          other.id !== id &&
          other.knowledgeBaseId === knowledgeBaseId &&
          [other.draft.title, other.versions?.at(-1)?.title].some((used) => used?.toLowerCase() === title.toLowerCase()),
      )
    const titleTaken = error(409, 'DOCUMENT_TITLE_ALREADY_EXISTS', 'Another document in this knowledge base has this title.')
    const isBaseHere = (baseId: unknown) => this.knowledgeBases.some((base) => base.id === baseId && base.projectId === projectId)

    if (!id) {
      if (method === 'GET') {
        const baseId = search.get('knowledgeBaseId')
        const matching = documents.filter((document) => !baseId || document.knowledgeBaseId === baseId)
        return this.page(matching.map((document) => this.documentView(me, document)), search)
      }
      if (!isBaseHere(input.knowledgeBaseId)) return error(404, 'KNOWLEDGE_BASE_NOT_FOUND')
      if (isTitleTaken(input.knowledgeBaseId, String(input.title))) return titleTaken
      const created: MockDocument = {
        id: uuid('document'),
        projectId,
        knowledgeBaseId: String(input.knowledgeBaseId),
        enabled: true,
        revision: 1,
        draft: content(1),
      }
      this.documents.push(created)
      return { status: 201, body: this.documentView(me, created) }
    }

    const document = documents.find((candidate) => candidate.id === id)
    if (!document) return error(404, 'DOCUMENT_NOT_FOUND')
    if (isDraft) {
      if (method === 'PUT') {
        if (input.revision !== document.draft.revision) {
          return error(409, 'DOCUMENT_DRAFT_REVISION_CONFLICT', 'Someone else saved this draft.')
        }
        if (isTitleTaken(document.knowledgeBaseId, String(input.title))) return titleTaken
        document.draft = content(document.draft.revision + 1)
        document.hasDraft = true
      }
      return { status: 200, body: { ...document.draft, documentId: id, updatedBy: this.person(document.draft.updatedBy) } }
    }
    if (method === 'DELETE') {
      this.documents.splice(this.documents.indexOf(document), 1)
      return { status: 204 }
    }
    if (method === 'PATCH') {
      if (input.revision !== document.revision) return error(409, 'DOCUMENT_REVISION_CONFLICT', 'The document changed.')
      if (input.knowledgeBaseId !== undefined) {
        if (!isBaseHere(input.knowledgeBaseId)) return error(404, 'KNOWLEDGE_BASE_NOT_FOUND')
        if (isTitleTaken(input.knowledgeBaseId, document.draft.title)) return titleTaken
      }
      Object.assign(document, input, { revision: document.revision + 1 })
    }
    return { status: 200, body: this.documentView(me, document) }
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
