import type { Requester } from '@/api/api-client'
import { asObject, invalidResponse, nullableString, pageOf, requiredString, type Decoder } from '@/api/decoders'
import { MAX_PAGE_SIZE } from '@/api/pagination'
import type { ListResource } from '@/api/queries'
import { fetchAllPages } from '@/features/access/grants'
import {
  decodeAuthenticationType,
  decodeBoolean,
  decodeMcpTemplate,
  decodeVersionNumber,
  type McpAuthenticationType,
} from '@/features/mcp-templates/mcp-template-api'
import { projectKeys, projectPath } from '@/features/projects/project-api'

const TEST_RESULTS = ['UNTESTED', 'SUCCESS', 'FAILED'] as const
export type McpTestResult = (typeof TEST_RESULTS)[number]

/** A header a connection sends. The backend never returns the value of a secret one. */
export type McpConnectionHeader = { name: string; value: string | null; isSecret: boolean }

export type McpConnectionSummary = {
  id: string
  name: string
  templateName: string
  templateVersionNumber: number
  /** The version it can be upgraded to, or null when there is none. */
  availableVersionNumber: number | null
  enabled: boolean
  testResult: McpTestResult
  /** Why the latest test failed, as a sentence to show, or null when it did not. */
  testFailureDescription: string | null
  testedAt: string | null
}

export type McpConnection = McpConnectionSummary & {
  description: string | null
  authenticationType: McpAuthenticationType
  url: string
  apiKeyHeaderName: string | null
  headers: McpConnectionHeader[]
  /** Rises with every saved change. An edit made from an older one is refused. */
  version: number
}

/** A header in a proposed upgrade. `hasStoredValue` means its secret is kept if none is entered. */
export type McpProposedHeader = McpConnectionHeader & { hasStoredValue: boolean }

/** What an upgrade would change the connection to, for the user to review and complete. */
export type McpUpgradeProposal = {
  version: number
  templateVersionNumber: number
  templateDescription: string | null
  url: string
  authenticationType: McpAuthenticationType
  isCredentialEntryRequired: boolean
  apiKeyHeaderName: string | null
  headers: McpProposedHeader[]
}

export type McpCredentials = { bearerToken: string } | { apiKey: string } | { username: string; password: string }

/** Settings as a request sends them. Null credentials or a null secret keep the stored ones. */
export type McpServerSettings = {
  url: string
  headers: McpConnectionHeader[]
  apiKeyHeaderName: string | null
  credentials: McpCredentials | null
}

export type McpConnectionInput = McpServerSettings & { name: string; description: string | null }

function decodeTestResult(value: unknown): McpTestResult {
  const result = TEST_RESULTS.find((candidate) => candidate === value)

  if (!result) throw invalidResponse('testResult')
  return result
}

function decodeHeaders<T>(value: unknown, decodeItem: Decoder<T>): T[] {
  if (!Array.isArray(value)) throw invalidResponse('headers')
  return value.map(decodeItem)
}

const decodeHeader: Decoder<McpConnectionHeader> = (json) => {
  const object = asObject(json, 'header')
  return {
    name: requiredString(object, 'name'),
    value: nullableString(object, 'value'),
    isSecret: decodeBoolean(object.isSecret, 'isSecret'),
  }
}

const decodeProposedHeader: Decoder<McpProposedHeader> = (json) => ({
  ...decodeHeader(json),
  hasStoredValue: decodeBoolean(asObject(json, 'header').hasStoredValue, 'hasStoredValue'),
})

export const decodeMcpConnectionSummary: Decoder<McpConnectionSummary> = (json) => {
  const object = asObject(json, 'MCP connection')
  return {
    id: requiredString(object, 'id'),
    name: requiredString(object, 'name'),
    templateName: requiredString(object, 'templateName'),
    templateVersionNumber: decodeVersionNumber(object.templateVersionNumber),
    availableVersionNumber: object.availableVersionNumber === null ? null : decodeVersionNumber(object.availableVersionNumber),
    enabled: decodeBoolean(object.enabled, 'enabled'),
    testResult: decodeTestResult(object.testResult),
    testFailureDescription: nullableString(object, 'testFailureDescription'),
    testedAt: nullableString(object, 'testedAt'),
  }
}

export const decodeMcpConnection: Decoder<McpConnection> = (json) => {
  const object = asObject(json, 'MCP connection')
  return {
    ...decodeMcpConnectionSummary(json),
    description: nullableString(object, 'description'),
    authenticationType: decodeAuthenticationType(object.authenticationType),
    url: requiredString(object, 'url'),
    apiKeyHeaderName: nullableString(object, 'apiKeyHeaderName'),
    headers: decodeHeaders(object.headers, decodeHeader),
    version: decodeVersionNumber(object.version),
  }
}

export const decodeMcpUpgradeProposal: Decoder<McpUpgradeProposal> = (json) => {
  const object = asObject(json, 'MCP upgrade')
  return {
    version: decodeVersionNumber(object.version),
    templateVersionNumber: decodeVersionNumber(object.templateVersionNumber),
    templateDescription: nullableString(object, 'templateDescription'),
    url: requiredString(object, 'url'),
    authenticationType: decodeAuthenticationType(object.authenticationType),
    isCredentialEntryRequired: decodeBoolean(object.isCredentialEntryRequired, 'isCredentialEntryRequired'),
    apiKeyHeaderName: nullableString(object, 'apiKeyHeaderName'),
    headers: decodeHeaders(object.headers, decodeProposedHeader),
  }
}

/** Under the project's key, so leaving the project drops them. */
export const mcpConnectionKeys = {
  all: (me: string, projectId: string) => [...projectKeys.project(me, projectId), 'mcp-connections'] as const,
  lists: (me: string, projectId: string) => [...mcpConnectionKeys.all(me, projectId), 'list'] as const,
  /** The connection and its proposed upgrade. */
  connection: (me: string, projectId: string, connectionId: string) =>
    [...mcpConnectionKeys.all(me, projectId), 'connection', connectionId] as const,
  details: (me: string, projectId: string, connectionId: string) =>
    [...mcpConnectionKeys.connection(me, projectId, connectionId), 'details'] as const,
  upgrade: (me: string, projectId: string, connectionId: string) =>
    [...mcpConnectionKeys.connection(me, projectId, connectionId), 'upgrade'] as const,
  createOptions: (me: string, projectId: string) => [...mcpConnectionKeys.all(me, projectId), 'create-options'] as const,
}

const connectionsPath = (projectId: string) => `${projectPath(projectId)}/mcp-connections`
const connectionPath = (projectId: string, connectionId: string) =>
  `${connectionsPath(projectId)}/${encodeURIComponent(connectionId)}`

export function mcpConnectionList(me: string, projectId: string): ListResource<McpConnectionSummary> {
  return {
    key: mcpConnectionKeys.lists(me, projectId),
    path: connectionsPath(projectId),
    decodeItem: decodeMcpConnectionSummary,
  }
}

/** Every template the project can choose, each at its latest version, and the names its connections already use. */
export async function fetchCreateOptions(requester: Requester, projectId: string, signal?: AbortSignal) {
  const read = <T,>(path: string, decodeItem: Decoder<T>) =>
    fetchAllPages((page) =>
      requester.request(`${path}?page=${page}&size=${MAX_PAGE_SIZE}`, { signal, decode: pageOf(decodeItem) }),
    )
  const [templates, connections] = await Promise.all([
    read(`${projectPath(projectId)}/mcp-templates`, decodeMcpTemplate),
    read(connectionsPath(projectId), decodeMcpConnectionSummary),
  ])
  return { templates, usedNames: connections.map(({ name }) => name) }
}

export function fetchMcpConnection(requester: Requester, projectId: string, connectionId: string, signal?: AbortSignal) {
  return requester.request(connectionPath(projectId, connectionId), { signal, decode: decodeMcpConnection })
}

export function createMcpConnection(
  requester: Requester,
  projectId: string,
  template: { templateId: string; templateVersionNumber: number },
  input: McpConnectionInput,
) {
  return requester.request(connectionsPath(projectId), {
    method: 'POST',
    body: { ...template, ...input },
    decode: decodeMcpConnection,
  })
}

/** Saves an edit, refused if `version` is no longer the current one. */
export function saveMcpConnection(
  requester: Requester,
  projectId: string,
  connectionId: string,
  version: number,
  input: McpConnectionInput,
) {
  return requester.request(connectionPath(projectId, connectionId), {
    method: 'PUT',
    body: { version, ...input },
    decode: decodeMcpConnection,
  })
}

export function changeMcpConnectionEnabled(requester: Requester, projectId: string, connectionId: string, enabled: boolean) {
  return requester.request(`${connectionPath(projectId, connectionId)}/enabled`, {
    method: 'PATCH',
    body: { enabled },
    decode: decodeMcpConnection,
  })
}

/** Resolves for a failed test too: the result is in the connection. */
export function testMcpConnection(requester: Requester, projectId: string, connectionId: string) {
  return requester.request(`${connectionPath(projectId, connectionId)}/test`, { method: 'POST', decode: decodeMcpConnection })
}

export function fetchUpgradeProposal(requester: Requester, projectId: string, connectionId: string, signal?: AbortSignal) {
  return requester.request(`${connectionPath(projectId, connectionId)}/upgrade`, { signal, decode: decodeMcpUpgradeProposal })
}

/** Tests the settings, then changes version and settings together. A failed test changes nothing. */
export function upgradeMcpConnection(
  requester: Requester,
  projectId: string,
  connectionId: string,
  proposal: Pick<McpUpgradeProposal, 'version' | 'templateVersionNumber'>,
  settings: McpServerSettings,
) {
  return requester.request(`${connectionPath(projectId, connectionId)}/upgrade`, {
    method: 'POST',
    body: { version: proposal.version, templateVersionNumber: proposal.templateVersionNumber, ...settings },
    decode: decodeMcpConnection,
  })
}

export function deleteMcpConnection(requester: Requester, projectId: string, connectionId: string) {
  return requester.request(connectionPath(projectId, connectionId), { method: 'DELETE' })
}
