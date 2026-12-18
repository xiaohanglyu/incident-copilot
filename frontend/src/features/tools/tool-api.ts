import type { Requester } from '@/api/api-client'
import { asObject, invalidResponse, pageOf, requiredString, type Decoder } from '@/api/decoders'
import { pageSearchParams } from '@/api/pagination'
import { userQueryKey } from '@/features/session/session-context'

/** One input a tool accepts, read from its JSON Schema. */
export type ToolInput = {
  name: string
  /** One or more JSON Schema types, such as `string` or `integer`. */
  types: string[]
  isRequired: boolean
  description: string | null
  minimum?: number
  maximum?: number
  maxLength?: number
}

/** A permission the caller needs for the tool to run, and what it is checked against. */
export type ToolPermission = { permission: string; target: string }

/** A registered tool. The catalog never returns credentials or connection settings. */
export type Tool = {
  name: string
  description: string
  source: string
  riskLevel: string
  available: boolean
  inputs: ToolInput[]
  requiredPermissions: ToolPermission[]
}

function decodeInputs(json: unknown): ToolInput[] {
  const schema = asObject(json, 'inputSchema')
  const properties = asObject(schema.properties ?? {}, 'inputSchema.properties')
  const required = schema.required ?? []
  if (!Array.isArray(required) || !required.every((name) => typeof name === 'string')) throw invalidResponse('required')

  return Object.entries(properties).map(([name, value]) => {
    const property = asObject(value, `input ${name}`)
    const types = typeof property.type === 'string' ? [property.type] : property.type
    if (!Array.isArray(types) || types.length === 0 || !types.every((type) => typeof type === 'string')) {
      throw invalidResponse(`type of ${name}`)
    }
    const description = typeof property.description === 'string' ? property.description : null
    return {
      name, types, isRequired: required.includes(name), description,
      minimum: typeof property.minimum === 'number' ? property.minimum : undefined,
      maximum: typeof property.maximum === 'number' ? property.maximum : undefined,
      maxLength: typeof property.maxLength === 'number' ? property.maxLength : undefined,
    }
  })
}

function decodePermission(json: unknown): ToolPermission {
  const object = asObject(json, 'required permission')
  return { permission: requiredString(object, 'permission'), target: requiredString(object, 'target') }
}

export const decodeTool: Decoder<Tool> = (json) => {
  const object = asObject(json, 'tool')
  if (typeof object.available !== 'boolean') throw invalidResponse('available')
  if (!Array.isArray(object.requiredPermissions)) throw invalidResponse('requiredPermissions')
  return {
    name: requiredString(object, 'name'),
    description: requiredString(object, 'description'),
    source: requiredString(object, 'source'),
    riskLevel: requiredString(object, 'riskLevel'),
    available: object.available,
    inputs: decodeInputs(object.inputSchema),
    requiredPermissions: object.requiredPermissions.map(decodePermission),
  }
}

export const toolKeys = {
  all: (me: string, page: number, size: number) => userQueryKey(me, 'tools', { page, size }),
  project: (me: string, projectId: string, page: number, size: number) =>
    userQueryKey(me, 'project-tools', projectId, { page, size }),
}

/** Every registered tool, available or not. */
export function fetchTools(requester: Requester, page: number, size: number, signal?: AbortSignal) {
  return requester.request(`/api/v1/tools?${pageSearchParams({ page, size })}`, { signal, decode: pageOf(decodeTool) })
}

/** Only the tools available in the project. */
export function fetchProjectTools(requester: Requester, projectId: string, page: number, size: number, signal?: AbortSignal) {
  return requester.request(`/api/v1/projects/${encodeURIComponent(projectId)}/tools?${pageSearchParams({ page, size })}`, {
    signal,
    decode: pageOf(decodeTool),
  })
}

const SOURCE_LABELS: Record<string, string> = { BUILT_IN: 'Built-in' }
const RISK_LABELS: Record<string, string> = { READ_ONLY: 'Read-only' }
const TARGET_LABELS: Record<string, string> = {
  CURRENT_INCIDENT: 'on the current incident',
  RETURNED_INCIDENTS: 'on each returned incident',
}

export const sourceLabel = (source: string) => SOURCE_LABELS[source] ?? source
export const riskLabel = (riskLevel: string) => RISK_LABELS[riskLevel] ?? riskLevel
export const targetLabel = (target: string) => TARGET_LABELS[target] ?? `on ${target}`

export type ToolScope = { projectId: string; incidentId: string; sessionId: string }

export function executeTool(requester: Requester, scope: ToolScope, toolName: string, inputs: Record<string, string | number>) {
  const project = encodeURIComponent(scope.projectId)
  const incident = encodeURIComponent(scope.incidentId)
  const session = encodeURIComponent(scope.sessionId)
  const path = `/api/v1/projects/${project}/incidents/${incident}/investigation-sessions/${session}/tool-executions`
  return requester.request(path, {
    method: 'POST',
    body: { toolName, arguments: inputs },
    decode: (json) => {
      const execution = asObject(json, 'tool execution')
      const duration = execution.durationMs
      if (execution.toolName !== toolName || execution.status !== 'SUCCEEDED' || !('data' in execution)
          || typeof duration !== 'number' || !Number.isSafeInteger(duration) || duration < 0) {
        throw invalidResponse('tool execution')
      }
      return { executionId: requiredString(execution, 'executionId'), durationMs: duration, data: execution.data }
    },
  })
}
