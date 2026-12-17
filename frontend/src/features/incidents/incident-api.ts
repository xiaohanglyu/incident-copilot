import type { Requester } from '@/api/api-client'
import { asObject, invalidResponse, nullableString, pageOf, requiredString, type Decoder } from '@/api/decoders'
import { pageSearchParams } from '@/api/pagination'
import { projectKeys, projectPath } from '@/features/projects/project-api'

export const SEVERITIES = ['SEV1', 'SEV2', 'SEV3', 'SEV4'] as const
export const STATUSES = ['OPEN', 'INVESTIGATING', 'RESOLVED', 'CLOSED', 'CANCELLED'] as const
export const TRANSITIONS = ['START_INVESTIGATION', 'CONFIRM_RESOLUTION', 'REOPEN', 'CLOSE', 'CANCEL'] as const

export type Severity = (typeof SEVERITIES)[number]
export type IncidentStatus = (typeof STATUSES)[number]
export type TransitionName = (typeof TRANSITIONS)[number]
export type EventType = 'CREATED' | 'DETAILS_UPDATED' | 'STATUS_CHANGED'

export type UserReference = { id: string; displayName: string | null }

export type TransitionAction = {
  name: TransitionName
  targetStatus: IncidentStatus
  isReasonRequired: boolean
  /** Why it cannot be taken yet, such as POSTMORTEM_REVIEW_REQUIRED, or null. */
  blockedBy: string | null
}

export type Incident = {
  id: string
  incidentNumber: string
  projectId: string
  title: string
  description: string
  severity: Severity
  status: IncidentStatus
  affectedServices: string[]
  symptoms: string | null
  occurredAt: string | null
  additionalContext: string | null
  createdBy: UserReference
  investigator: UserReference
  createdAt: string
  updatedAt: string
  version: number
  actions: {
    canEditDetails: boolean
    transitions: TransitionAction[]
    /** Whether this user may read the incident's investigation conversation. */
    canViewInvestigationHistory: boolean
    /** Whether this user may send an investigation message now: the investigator, in OPEN or INVESTIGATING. */
    canSendInvestigationMessage: boolean
  }
}

export type IncidentSummary = Pick<
  Incident,
  'id' | 'incidentNumber' | 'title' | 'severity' | 'status' | 'investigator' | 'createdAt' | 'updatedAt'
>

export type IncidentEvent = {
  id: string
  version: number
  eventType: EventType
  actor: UserReference
  previousStatus: IncidentStatus | null
  newStatus: IncidentStatus | null
  reason: string | null
  createdAt: string
}

/** What a reporter fills in. Empty strings mean "not given". */
export type IncidentDraft = {
  title: string
  description: string
  severity: Severity | ''
  affectedServices: string
  symptoms: string
  /** A local date and time from the input, or empty when unknown. */
  occurredAt: string
  additionalContext: string
}

export type IncidentFilters = {
  query?: string
  status?: IncidentStatus
  severity?: Severity
  investigatorId?: string
}

function oneOf<T extends string>(values: readonly T[], value: unknown, what: string): T {
  if (typeof value === 'string' && (values as readonly string[]).includes(value)) return value as T
  throw invalidResponse(what)
}

function nullableOneOf<T extends string>(values: readonly T[], value: unknown, what: string): T | null {
  return value === null || value === undefined ? null : oneOf(values, value, what)
}

function version(value: unknown): number {
  if (typeof value !== 'number' || !Number.isInteger(value) || value < 1) throw invalidResponse('version')
  return value
}

const decodeUser = (json: unknown): UserReference => {
  const object = asObject(json, 'user')
  return { id: requiredString(object, 'id'), displayName: nullableString(object, 'displayName') }
}

const decodeTransition = (json: unknown): TransitionAction => {
  const object = asObject(json, 'transition')
  if (typeof object.isReasonRequired !== 'boolean') throw invalidResponse('isReasonRequired')
  return {
    name: oneOf(TRANSITIONS, object.name, 'transition'),
    targetStatus: oneOf(STATUSES, object.targetStatus, 'targetStatus'),
    isReasonRequired: object.isReasonRequired,
    blockedBy: nullableString(object, 'blockedBy'),
  }
}

export const decodeIncident: Decoder<Incident> = (json) => {
  const object = asObject(json, 'incident')
  const actions = asObject(object.actions, 'actions')
  if (
    typeof actions.canEditDetails !== 'boolean' ||
    !Array.isArray(actions.transitions) ||
    typeof actions.canViewInvestigationHistory !== 'boolean' ||
    typeof actions.canSendInvestigationMessage !== 'boolean'
  ) {
    throw invalidResponse('actions')
  }
  if (!Array.isArray(object.affectedServices) || object.affectedServices.some((service) => typeof service !== 'string')) {
    throw invalidResponse('affectedServices')
  }
  return {
    id: requiredString(object, 'id'),
    incidentNumber: requiredString(object, 'incidentNumber'),
    projectId: requiredString(object, 'projectId'),
    title: requiredString(object, 'title'),
    description: requiredString(object, 'description'),
    severity: oneOf(SEVERITIES, object.severity, 'severity'),
    status: oneOf(STATUSES, object.status, 'status'),
    affectedServices: object.affectedServices as string[],
    symptoms: nullableString(object, 'symptoms'),
    occurredAt: nullableString(object, 'occurredAt'),
    additionalContext: nullableString(object, 'additionalContext'),
    createdBy: decodeUser(object.createdBy),
    investigator: decodeUser(object.investigator),
    createdAt: requiredString(object, 'createdAt'),
    updatedAt: requiredString(object, 'updatedAt'),
    version: version(object.version),
    actions: {
      canEditDetails: actions.canEditDetails,
      transitions: actions.transitions.map(decodeTransition),
      canViewInvestigationHistory: actions.canViewInvestigationHistory,
      canSendInvestigationMessage: actions.canSendInvestigationMessage,
    },
  }
}

export const decodeIncidentSummary: Decoder<IncidentSummary> = (json) => {
  const object = asObject(json, 'incident')
  return {
    id: requiredString(object, 'id'),
    incidentNumber: requiredString(object, 'incidentNumber'),
    title: requiredString(object, 'title'),
    severity: oneOf(SEVERITIES, object.severity, 'severity'),
    status: oneOf(STATUSES, object.status, 'status'),
    investigator: decodeUser(object.investigator),
    createdAt: requiredString(object, 'createdAt'),
    updatedAt: requiredString(object, 'updatedAt'),
  }
}

export const decodeIncidentEvent: Decoder<IncidentEvent> = (json) => {
  const object = asObject(json, 'event')
  return {
    id: requiredString(object, 'id'),
    version: version(object.version),
    eventType: oneOf(['CREATED', 'DETAILS_UPDATED', 'STATUS_CHANGED'] as const, object.eventType, 'eventType'),
    actor: decodeUser(object.actor),
    previousStatus: nullableOneOf(STATUSES, object.previousStatus, 'previousStatus'),
    newStatus: nullableOneOf(STATUSES, object.newStatus, 'newStatus'),
    reason: nullableString(object, 'reason'),
    createdAt: requiredString(object, 'createdAt'),
  }
}

/**
 * Every incident query sits under its project's key, so leaving the project, signing out
 * or a session ending drops them with the rest of the project's data.
 */
export const incidentKeys = {
  all: (userId: string, projectId: string) => [...projectKeys.project(userId, projectId), 'incidents'] as const,
  lists: (userId: string, projectId: string) => [...incidentKeys.all(userId, projectId), 'list'] as const,
  list: (userId: string, projectId: string, filters: IncidentFilters, page: number, size: number) =>
    [...incidentKeys.lists(userId, projectId), { ...filters, page, size }] as const,
  incident: (userId: string, projectId: string, incidentId: string) =>
    [...incidentKeys.all(userId, projectId), 'incident', incidentId] as const,
  details: (userId: string, projectId: string, incidentId: string) =>
    [...incidentKeys.incident(userId, projectId, incidentId), 'details'] as const,
  timeline: (userId: string, projectId: string, incidentId: string, page: number) =>
    [...incidentKeys.incident(userId, projectId, incidentId), 'timeline', page] as const,
}

const incidentsPath = (projectId: string) => `${projectPath(projectId)}/incidents`
const incidentPath = (projectId: string, incidentId: string) =>
  `${incidentsPath(projectId)}/${encodeURIComponent(incidentId)}`

export function fetchIncidents(
  requester: Requester,
  projectId: string,
  filters: IncidentFilters,
  page: number,
  size: number,
  signal?: AbortSignal,
) {
  return requester.request(`${incidentsPath(projectId)}?${pageSearchParams({ page, size }, filters)}`, {
    signal,
    decode: pageOf(decodeIncidentSummary),
  })
}

export function fetchIncident(requester: Requester, projectId: string, incidentId: string, signal?: AbortSignal) {
  return requester.request(incidentPath(projectId, incidentId), { signal, decode: decodeIncident })
}

export function fetchTimeline(
  requester: Requester,
  projectId: string,
  incidentId: string,
  page: number,
  size: number,
  signal?: AbortSignal,
) {
  return requester.request(`${incidentPath(projectId, incidentId)}/timeline?page=${page}&size=${size}`, {
    signal,
    decode: pageOf(decodeIncidentEvent),
  })
}

/** The request fields for a draft: trimmed, with blanks left out or cleared. */
export function draftBody(draft: IncidentDraft) {
  const optional = (value: string) => value.trim() || null
  return {
    title: draft.title.trim(),
    description: draft.description.trim(),
    severity: draft.severity,
    affectedServices: splitServices(draft.affectedServices),
    symptoms: optional(draft.symptoms),
    occurredAt: draft.occurredAt === '' ? null : new Date(draft.occurredAt).toISOString(),
    additionalContext: optional(draft.additionalContext),
  }
}

/** Services typed as a comma- or line-separated list, without blanks or repeats. */
export function splitServices(text: string): string[] {
  const services = text
    .split(/[,\n]/)
    .map((service) => service.trim())
    .filter((service) => service !== '')
  return [...new Set(services)]
}

export function createIncident(requester: Requester, projectId: string, draft: IncidentDraft) {
  return requester.request(incidentsPath(projectId), { method: 'POST', body: draftBody(draft), decode: decodeIncident })
}

export function updateIncident(requester: Requester, projectId: string, incidentId: string, draft: IncidentDraft, expectedVersion: number) {
  return requester.request(incidentPath(projectId, incidentId), {
    method: 'PATCH',
    body: { ...draftBody(draft), version: expectedVersion },
    decode: decodeIncident,
  })
}

export function changeIncidentStatus(
  requester: Requester,
  projectId: string,
  incidentId: string,
  change: { status: IncidentStatus; version: number; reason?: string },
) {
  const reason = change.reason?.trim()
  return requester.request(`${incidentPath(projectId, incidentId)}/status`, {
    method: 'PATCH',
    body: { status: change.status, version: change.version, ...(reason ? { reason } : {}) },
    decode: decodeIncident,
  })
}
