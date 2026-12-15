import type { Requester } from '@/api/api-client'
import { asObject, invalidResponse, nullableString, pageOf, requiredString, type Decoder } from '@/api/decoders'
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

export const decodeProjectPage = pageOf(decodeProject)

export const projectKeys = {
  /** Every project list of this user, on any page. */
  lists: (userId: string) => userQueryKey(userId, 'projects'),
  list: (userId: string, page: number, size: number) => userQueryKey(userId, 'projects', { page, size }),
  /** Everything about one project: details, members. Removed when the user switches away. */
  project: (userId: string, projectId: string) => userQueryKey(userId, 'project', projectId),
}

export function projectPath(projectId: string) {
  return `/api/v1/projects/${encodeURIComponent(projectId)}`
}

export function fetchProjects(requester: Requester, page: number, size: number, signal?: AbortSignal) {
  return requester.request(`/api/v1/projects?page=${page}&size=${size}`, { signal, decode: decodeProjectPage })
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
