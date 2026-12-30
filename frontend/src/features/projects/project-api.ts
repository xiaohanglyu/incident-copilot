import type { Requester } from '@/api/api-client'
import { asObject, invalidResponse, nullableString, requiredString, type Decoder } from '@/api/decoders'
import type { ListResource } from '@/api/queries'
import { userQueryKey } from '@/features/session/session-context'

export type ProjectStatus = 'ACTIVE' | 'DISABLED'

export type Project = {
  id: string
  name: string
  description: string | null
  status: ProjectStatus
  createdAt: string
  updatedAt: string
}

export function decodeStatus(value: string): ProjectStatus {
  if (value === 'ACTIVE' || value === 'DISABLED') return value
  throw invalidResponse('status')
}

export const decodeProject: Decoder<Project> = (json) => {
  const object = asObject(json, 'project')
  return {
    id: requiredString(object, 'id'),
    name: requiredString(object, 'name'),
    description: nullableString(object, 'description'),
    status: decodeStatus(requiredString(object, 'status')),
    createdAt: requiredString(object, 'createdAt'),
    updatedAt: requiredString(object, 'updatedAt'),
  }
}

export const projectKeys = {
  /** Every project list of this user, on any page. */
  lists: (userId: string) => userQueryKey(userId, 'projects'),
  /** Everything about one project: details, members. Removed when the user switches away. */
  project: (userId: string, projectId: string) => userQueryKey(userId, 'project', projectId),
}

/** The admin's list of every project, cached apart from the user's own list. */
export const adminProjectKeys = {
  all: (userId: string) => userQueryKey(userId, 'admin-projects'),
}

export function projectPath(projectId: string) {
  return `/api/v1/projects/${encodeURIComponent(projectId)}`
}

/** The projects the user can see. */
export function projectList(userId: string): ListResource<Project> {
  return { key: projectKeys.lists(userId), path: '/api/v1/projects', decodeItem: decodeProject }
}

export function fetchProject(requester: Requester, projectId: string, signal?: AbortSignal) {
  return requester.request(projectPath(projectId), { signal, decode: decodeProject })
}

export type ProjectDetails = { name: string; description: string }

export function updateProject(requester: Requester, projectId: string, details: ProjectDetails) {
  return requester.request(projectPath(projectId), {
    method: 'PATCH',
    body: { name: details.name.trim(), description: details.description.trim() || null },
    decode: decodeProject,
  })
}
