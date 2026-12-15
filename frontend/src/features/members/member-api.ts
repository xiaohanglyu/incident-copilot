import type { Requester } from '@/api/api-client'
import { asObject, invalidResponse, nullableString, pageOf, requiredString, type Decoder } from '@/api/decoders'
import { isProjectRole, sortRoles, type ProjectRole } from '@/features/access/roles'
import { decodeStatus, projectKeys, projectPath, type ProjectStatus } from '@/features/projects/project-api'

export type Member = {
  userId: string
  displayName: string | null
  email: string | null
  status: ProjectStatus
  roles: ProjectRole[]
}

export const decodeMember: Decoder<Member> = (json) => {
  const object = asObject(json, 'member')
  if (!Array.isArray(object.roles)) throw invalidResponse('roles')
  const roles = object.roles.map((role) => {
    if (typeof role !== 'string' || !isProjectRole(role)) throw invalidResponse('role')
    return role
  })
  return {
    userId: requiredString(object, 'userId'),
    displayName: nullableString(object, 'displayName'),
    email: nullableString(object, 'email'),
    status: decodeStatus(requiredString(object, 'status')),
    roles: sortRoles(roles),
  }
}

export const memberKeys = {
  lists: (userId: string, projectId: string) => [...projectKeys.project(userId, projectId), 'members'] as const,
  list: (userId: string, projectId: string, page: number, size: number) =>
    [...projectKeys.project(userId, projectId), 'members', { page, size }] as const,
}

const membersPath = (projectId: string) => `${projectPath(projectId)}/members`

export function fetchMembers(requester: Requester, projectId: string, page: number, size: number, signal?: AbortSignal) {
  return requester.request(`${membersPath(projectId)}?page=${page}&size=${size}`, { signal, decode: pageOf(decodeMember) })
}

/** One field takes an email or a user UUID. Which one it is decides the request body. */
export type MemberIdentifier = { userId: string } | { email: string }

const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i
const EMAIL_PATTERN = /^[^\s@]+@[^\s@]+$/

export const MAX_EMAIL_LENGTH = 320

/** The identifier, or a message for the field when it cannot be one. */
export function parseMemberIdentifier(input: string): MemberIdentifier | { error: string } {
  const value = input.trim()
  if (value === '') return { error: 'Enter an email address or a user ID.' }
  if (UUID_PATTERN.test(value)) return { userId: value.toLowerCase() }
  if (value.length > MAX_EMAIL_LENGTH) return { error: `Use ${MAX_EMAIL_LENGTH} characters or fewer.` }
  if (EMAIL_PATTERN.test(value)) return { email: value }
  return { error: 'Enter a complete email address, such as alex@example.com, or a user ID.' }
}

export function addMember(requester: Requester, projectId: string, identifier: MemberIdentifier, roles: ProjectRole[]) {
  return requester.request(membersPath(projectId), {
    method: 'POST',
    body: { ...identifier, roles },
    decode: decodeMember,
  })
}

export function replaceMemberRoles(requester: Requester, projectId: string, userId: string, roles: ProjectRole[]) {
  return requester.request(`${membersPath(projectId)}/${encodeURIComponent(userId)}/roles`, {
    method: 'PUT',
    body: { roles },
  })
}

export function removeMember(requester: Requester, projectId: string, userId: string) {
  return requester.request(`${membersPath(projectId)}/${encodeURIComponent(userId)}`, { method: 'DELETE' })
}
