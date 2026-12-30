import type { Requester } from '@/api/api-client'
import { asObject, invalidResponse, nullableString, pageOf, requiredString, type Decoder } from '@/api/decoders'
import { MAX_PAGE_SIZE } from '@/api/pagination'
import type { ListResource } from '@/api/queries'
import { fetchAllPages } from '@/features/access/grants'
import { incidentKeys } from '@/features/incidents/incident-api'
import { readStreamedReply } from '@/features/project-chat/chat-api'
import { projectPath } from '@/features/projects/project-api'
import type { Session } from '@/features/session/session'
import type { UserReference } from '@/features/users/user-api'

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
  sessions: (userId: string, projectId: string, incidentId: string) =>
    [...investigationKeys.all(userId, projectId, incidentId), 'sessions'] as const,
  sessionById: (userId: string, projectId: string, incidentId: string, sessionId: string) =>
    [...investigationKeys.all(userId, projectId, incidentId), 'sessions', sessionId] as const,
  messages: (userId: string, projectId: string, incidentId: string, sessionId: string) =>
    [...investigationKeys.all(userId, projectId, incidentId), 'sessions', sessionId, 'messages'] as const,
}

const sessionsPath = (projectId: string, incidentId: string) =>
  `${projectPath(projectId)}/incidents/${encodeURIComponent(incidentId)}/investigation-sessions`
const firstMessagePath = (projectId: string, incidentId: string) =>
  `${sessionsPath(projectId, incidentId)}/default/messages`
const messagesPath = (projectId: string, incidentId: string, sessionId: string) =>
  `${sessionsPath(projectId, incidentId)}/${encodeURIComponent(sessionId)}/messages`

/** What New Chat submits. */
export type NewSession = { modelId: string; title?: string }

/** A rename or a model change, against the session version last seen. */
export type SessionChange = { version: number; title: string } | { version: number; modelId: string }

/** The first Send: it creates the default session with this model. */
export type FirstMessage = { modelId: string; prompt: string; incidentVersion: number }

/** A later Send, against the session version the sender last saw. */
export type FollowUpMessage = { prompt: string; version: number }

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

/** Every session of the incident, newest first. */
export function fetchSessions(requester: Requester, projectId: string, incidentId: string, signal?: AbortSignal) {
  return fetchAllPages((page) =>
    requester.request(`${sessionsPath(projectId, incidentId)}?page=${page}&size=${MAX_PAGE_SIZE}`, {
      signal,
      decode: pageOf(decodeInvestigationSession),
    }),
  )
}

/** One session of the incident; a session of another incident is not found. */
export function fetchSession(requester: Requester, projectId: string, incidentId: string, sessionId: string, signal?: AbortSignal) {
  return requester.request(`${sessionsPath(projectId, incidentId)}/${encodeURIComponent(sessionId)}`, {
    signal,
    decode: decodeInvestigationSession,
  })
}

/** New Chat: an empty session with this model. Without a title the server names it New Chat. */
export function createSession(requester: Requester, projectId: string, incidentId: string, session: NewSession) {
  return requester.request(sessionsPath(projectId, incidentId), {
    method: 'POST',
    body: session,
    decode: decodeInvestigationSession,
  })
}

/** Renames the session or changes its model for later turns, never both at once. */
export function updateSession(
  requester: Requester,
  projectId: string,
  incidentId: string,
  sessionId: string,
  change: SessionChange,
) {
  return requester.request(`${sessionsPath(projectId, incidentId)}/${encodeURIComponent(sessionId)}`, {
    method: 'PATCH',
    body: change,
    decode: decodeInvestigationSession,
  })
}

/** The session's messages, newest first. */
export function messageList(
  userId: string,
  projectId: string,
  incidentId: string,
  sessionId: string,
): ListResource<InvestigationMessage> {
  return {
    key: investigationKeys.messages(userId, projectId, incidentId, sessionId),
    path: messagesPath(projectId, incidentId, sessionId),
    decodeItem: decodeInvestigationMessage,
  }
}

/** Creates the default session with this model and sends its first message. */
export function sendFirstMessage(
  requester: Requester,
  projectId: string,
  incidentId: string,
  message: FirstMessage,
  signal?: AbortSignal,
) {
  return requester.request(firstMessagePath(projectId, incidentId), {
    method: 'POST',
    body: message,
    signal,
    decode: decodeInvestigationMessage,
  })
}

/**
 * As {@link sendFirstMessage}, but passes each piece of the reply to `onText` as it
 * arrives. Resolves once the whole reply is saved; aborting the signal is Stop.
 */
export async function streamFirstMessage(
  session: Session,
  projectId: string,
  incidentId: string,
  message: FirstMessage,
  signal: AbortSignal,
  onText: (text: string) => void,
): Promise<void> {
  const path = firstMessagePath(projectId, incidentId)
  const response = await session.open(path, { method: 'POST', body: message, signal, accept: 'text/event-stream' })
  await readStreamedReply(response, signal, onText)
}

/** Sends a message in an existing session, with the session's own model. */
export function sendMessage(
  requester: Requester,
  projectId: string,
  incidentId: string,
  sessionId: string,
  message: FollowUpMessage,
  signal?: AbortSignal,
) {
  return requester.request(messagesPath(projectId, incidentId, sessionId), {
    method: 'POST',
    body: message,
    signal,
    decode: decodeInvestigationMessage,
  })
}

/** As {@link sendMessage}, but passes each piece of the reply to `onText` as it arrives. */
export async function streamMessage(
  session: Session,
  projectId: string,
  incidentId: string,
  sessionId: string,
  message: FollowUpMessage,
  signal: AbortSignal,
  onText: (text: string) => void,
): Promise<void> {
  const path = messagesPath(projectId, incidentId, sessionId)
  const response = await session.open(path, { method: 'POST', body: message, signal, accept: 'text/event-stream' })
  await readStreamedReply(response, signal, onText)
}
