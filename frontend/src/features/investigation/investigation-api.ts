import type { Requester } from '@/api/api-client'
import { asObject, invalidResponse, nullableString, pageOf, requiredString, type Decoder } from '@/api/decoders'
import { incidentKeys, type UserReference } from '@/features/incidents/incident-api'
import { projectPath } from '@/features/projects/project-api'

export const MESSAGE_ROLES = ['USER', 'ASSISTANT'] as const
export const MESSAGE_STATUSES = ['PENDING', 'COMPLETE', 'FAILED', 'INTERRUPTED'] as const

export type MessageRole = (typeof MESSAGE_ROLES)[number]
export type MessageStatus = (typeof MESSAGE_STATUSES)[number]

/** One saved conversation with a model about an incident. */
export type InvestigationSession = {
  id: string
  incidentId: string
  title: string
  isDefault: boolean
  modelId: string
  /** Whether the session's model can be called now. History stays readable when it cannot. */
  modelAvailable: boolean
  createdBy: UserReference
  createdAt: string
  updatedAt: string
  version: number
}

export type InvestigationMessage = {
  id: string
  sequence: number
  role: MessageRole
  /** Exactly as written or answered. Empty for a reply that never arrived. */
  content: string
  status: MessageStatus
  /** The model that answered; null for the user's own messages. */
  modelId: string | null
  createdAt: string
}

function oneOf<T extends string>(values: readonly T[], value: unknown, what: string): T {
  if (typeof value === 'string' && (values as readonly string[]).includes(value)) return value as T
  throw invalidResponse(what)
}

function positiveInteger(value: unknown, what: string): number {
  if (typeof value !== 'number' || !Number.isInteger(value) || value < 1) throw invalidResponse(what)
  return value
}

function bool(value: unknown, what: string): boolean {
  if (typeof value !== 'boolean') throw invalidResponse(what)
  return value
}

export const decodeInvestigationSession: Decoder<InvestigationSession> = (json) => {
  const object = asObject(json, 'investigation session')
  const creator = asObject(object.createdBy, 'createdBy')
  return {
    id: requiredString(object, 'id'),
    incidentId: requiredString(object, 'incidentId'),
    title: requiredString(object, 'title'),
    isDefault: bool(object.isDefault, 'isDefault'),
    modelId: requiredString(object, 'modelId'),
    modelAvailable: bool(object.modelAvailable, 'modelAvailable'),
    createdBy: { id: requiredString(creator, 'id'), displayName: nullableString(creator, 'displayName') },
    createdAt: requiredString(object, 'createdAt'),
    updatedAt: requiredString(object, 'updatedAt'),
    version: positiveInteger(object.version, 'version'),
  }
}

export const decodeInvestigationMessage: Decoder<InvestigationMessage> = (json) => {
  const object = asObject(json, 'investigation message')
  if (typeof object.content !== 'string') throw invalidResponse('content')
  return {
    id: requiredString(object, 'id'),
    sequence: positiveInteger(object.sequence, 'sequence'),
    role: oneOf(MESSAGE_ROLES, object.role, 'role'),
    content: object.content,
    status: oneOf(MESSAGE_STATUSES, object.status, 'status'),
    modelId: nullableString(object, 'modelId'),
    createdAt: requiredString(object, 'createdAt'),
  }
}

/**
 * Under the incident's key, which sits under the project's, so a status change, leaving
 * the project, or signing out refreshes or drops the conversation with the incident.
 */
export const investigationKeys = {
  all: (userId: string, projectId: string, incidentId: string) =>
    [...incidentKeys.incident(userId, projectId, incidentId), 'investigation'] as const,
  session: (userId: string, projectId: string, incidentId: string) =>
    [...investigationKeys.all(userId, projectId, incidentId), 'default-session'] as const,
  messages: (userId: string, projectId: string, incidentId: string, sessionId: string) =>
    [...investigationKeys.all(userId, projectId, incidentId), 'sessions', sessionId, 'messages'] as const,
}

const sessionsPath = (projectId: string, incidentId: string) =>
  `${projectPath(projectId)}/incidents/${encodeURIComponent(incidentId)}/investigation-sessions`

/** The incident's default session, or null when nobody has sent a message yet. */
export async function fetchDefaultSession(
  requester: Requester,
  projectId: string,
  incidentId: string,
  signal?: AbortSignal,
): Promise<InvestigationSession | null> {
  const session = await requester.request(`${sessionsPath(projectId, incidentId)}/default`, {
    signal,
    decode: decodeInvestigationSession,
  })
  return session ?? null
}

/** One page of the session's messages, newest first. */
export function fetchMessages(
  requester: Requester,
  projectId: string,
  incidentId: string,
  sessionId: string,
  page: number,
  size: number,
  signal?: AbortSignal,
) {
  return requester.request(
    `${sessionsPath(projectId, incidentId)}/${encodeURIComponent(sessionId)}/messages?page=${page}&size=${size}`,
    { signal, decode: pageOf(decodeInvestigationMessage) },
  )
}

/** Creates the default session with this model and sends its first message. */
export function sendFirstMessage(
  requester: Requester,
  projectId: string,
  incidentId: string,
  message: { modelId: string; prompt: string; incidentVersion: number },
) {
  return requester.request(`${sessionsPath(projectId, incidentId)}/default/messages`, {
    method: 'POST',
    body: message,
    decode: decodeInvestigationMessage,
  })
}

/** Sends a message in an existing session, with the session's own model. */
export function sendMessage(
  requester: Requester,
  projectId: string,
  incidentId: string,
  sessionId: string,
  message: { prompt: string; version: number },
) {
  return requester.request(`${sessionsPath(projectId, incidentId)}/${encodeURIComponent(sessionId)}/messages`, {
    method: 'POST',
    body: message,
    decode: decodeInvestigationMessage,
  })
}
