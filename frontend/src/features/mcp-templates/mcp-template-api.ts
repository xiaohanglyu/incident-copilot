import type { Requester } from '@/api/api-client'
import { asObject, invalidResponse, nullableString, requiredString, type Decoder } from '@/api/decoders'
import type { ListResource } from '@/api/queries'
import { userQueryKey } from '@/features/session/session-context'

export const AUTHENTICATION_TYPES = ['NONE', 'BEARER_TOKEN', 'API_KEY', 'BASIC'] as const
export type McpAuthenticationType = (typeof AUTHENTICATION_TYPES)[number]

/** A header a template suggests. A secret one never has a default value. */
export type McpHeaderDefinition = { name: string; defaultValue: string | null; isSecret: boolean }

/** One version of a template's settings. The backend never changes a saved version. */
export type McpTemplateVersion = {
  versionNumber: number
  description: string | null
  transport: string
  defaultUrl: string | null
  authenticationType: McpAuthenticationType
  headers: McpHeaderDefinition[]
  /** Null for a version that came with the application. */
  createdBy: { id: string; displayName: string | null } | null
  createdAt: string
}

export type McpTemplate = {
  id: string
  name: string
  enabled: boolean
  createdAt: string
  updatedAt: string
  latestVersion: McpTemplateVersion
}

export type McpTemplateSummary = {
  id: string
  name: string
  description: string | null
  versionNumber: number
  authenticationType: McpAuthenticationType
  enabled: boolean
  updatedAt: string
}

/** The settings a create or edit request sends. */
export type McpTemplateInput = {
  name: string
  description: string | null
  defaultUrl: string | null
  authenticationType: McpAuthenticationType
  headers: McpHeaderDefinition[]
}

export function decodeAuthenticationType(value: unknown): McpAuthenticationType {
  const type = AUTHENTICATION_TYPES.find((candidate) => candidate === value)
  if (!type) throw invalidResponse('authenticationType')
  return type
}

export function decodeVersionNumber(value: unknown): number {
  if (typeof value !== 'number' || !Number.isInteger(value) || value < 1) throw invalidResponse('versionNumber')
  return value
}

export function decodeBoolean(value: unknown, what: string): boolean {
  if (typeof value !== 'boolean') throw invalidResponse(what)
  return value
}

const decodeHeader = (json: unknown): McpHeaderDefinition => {
  const object = asObject(json, 'header')
  return {
    name: requiredString(object, 'name'),
    defaultValue: nullableString(object, 'defaultValue'),
    isSecret: decodeBoolean(object.isSecret, 'isSecret'),
  }
}

const decodeAuthor = (json: unknown): McpTemplateVersion['createdBy'] => {
  if (json === null) return null
  const object = asObject(json, 'createdBy')
  return { id: requiredString(object, 'id'), displayName: nullableString(object, 'displayName') }
}

export const decodeMcpTemplateVersion: Decoder<McpTemplateVersion> = (json) => {
  const object = asObject(json, 'MCP template version')
  if (!Array.isArray(object.headers)) throw invalidResponse('headers')
  return {
    versionNumber: decodeVersionNumber(object.versionNumber),
    description: nullableString(object, 'description'),
    transport: requiredString(object, 'transport'),
    defaultUrl: nullableString(object, 'defaultUrl'),
    authenticationType: decodeAuthenticationType(object.authenticationType),
    headers: object.headers.map(decodeHeader),
    createdBy: decodeAuthor(object.createdBy),
    createdAt: requiredString(object, 'createdAt'),
  }
}

export const decodeMcpTemplate: Decoder<McpTemplate> = (json) => {
  const object = asObject(json, 'MCP template')
  return {
    id: requiredString(object, 'id'),
    name: requiredString(object, 'name'),
    enabled: decodeBoolean(object.enabled, 'enabled'),
    createdAt: requiredString(object, 'createdAt'),
    updatedAt: requiredString(object, 'updatedAt'),
    latestVersion: decodeMcpTemplateVersion(object.latestVersion),
  }
}

export const decodeMcpTemplateSummary: Decoder<McpTemplateSummary> = (json) => {
  const object = asObject(json, 'MCP template')
  return {
    id: requiredString(object, 'id'),
    name: requiredString(object, 'name'),
    description: nullableString(object, 'description'),
    versionNumber: decodeVersionNumber(object.versionNumber),
    authenticationType: decodeAuthenticationType(object.authenticationType),
    enabled: decodeBoolean(object.enabled, 'enabled'),
    updatedAt: requiredString(object, 'updatedAt'),
  }
}

export const mcpTemplateKeys = {
  lists: (me: string) => userQueryKey(me, 'mcp-templates', 'list'),
  /** The template and its versions. */
  template: (me: string, templateId: string) => userQueryKey(me, 'mcp-templates', 'template', templateId),
  details: (me: string, templateId: string) => [...mcpTemplateKeys.template(me, templateId), 'details'] as const,
  versions: (me: string, templateId: string) => [...mcpTemplateKeys.template(me, templateId), 'versions'] as const,
}

const TEMPLATES_PATH = '/api/v1/mcp-templates'
const templatePath = (templateId: string) => `${TEMPLATES_PATH}/${encodeURIComponent(templateId)}`

export function mcpTemplateList(me: string): ListResource<McpTemplateSummary> {
  return { key: mcpTemplateKeys.lists(me), path: TEMPLATES_PATH, decodeItem: decodeMcpTemplateSummary }
}

/** Every saved version, newest first. */
export function mcpTemplateVersionList(me: string, templateId: string): ListResource<McpTemplateVersion> {
  return {
    key: mcpTemplateKeys.versions(me, templateId),
    path: `${templatePath(templateId)}/versions`,
    decodeItem: decodeMcpTemplateVersion,
  }
}

export function fetchMcpTemplate(requester: Requester, templateId: string, signal?: AbortSignal) {
  return requester.request(templatePath(templateId), { signal, decode: decodeMcpTemplate })
}

export function createMcpTemplate(requester: Requester, input: McpTemplateInput) {
  return requester.request(TEMPLATES_PATH, { method: 'POST', body: input, decode: decodeMcpTemplate })
}

/** Saves a new version, refused if `versionNumber` is no longer the latest one. */
export function saveMcpTemplate(requester: Requester, templateId: string, versionNumber: number, input: McpTemplateInput) {
  return requester.request(templatePath(templateId), {
    method: 'PUT',
    body: { ...input, versionNumber },
    decode: decodeMcpTemplate,
  })
}

export function changeMcpTemplateEnabled(requester: Requester, templateId: string, enabled: boolean) {
  return requester.request(`${templatePath(templateId)}/enabled`, {
    method: 'PATCH',
    body: { enabled },
    decode: decodeMcpTemplate,
  })
}

export function deleteMcpTemplate(requester: Requester, templateId: string) {
  return requester.request(templatePath(templateId), { method: 'DELETE' })
}

const AUTHENTICATION_LABELS: Record<McpAuthenticationType, string> = {
  NONE: 'None',
  BEARER_TOKEN: 'Bearer token',
  API_KEY: 'API key',
  BASIC: 'Basic',
}
const TRANSPORT_LABELS: Record<string, string> = { STREAMABLE_HTTP: 'Streamable HTTP' }

export const authenticationLabel = (type: McpAuthenticationType) => AUTHENTICATION_LABELS[type]
export const transportLabel = (transport: string) => TRANSPORT_LABELS[transport] ?? transport
