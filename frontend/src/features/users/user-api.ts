import type { Requester } from '@/api/api-client'
import { asObject, invalidResponse, nullableString, requiredString, type Decoder } from '@/api/decoders'
import type { ListResource } from '@/api/queries'
import { decodeStatus, type ProjectStatus } from '@/features/projects/project-api'
import { userQueryKey } from '@/features/session/session-context'

export type AccountStatus = ProjectStatus

/** A user named on another record, such as who reported an incident. */
export type UserReference = { id: string; displayName: string | null }

export type UserSummary = {
  id: string
  displayName: string | null
  email: string | null
  status: AccountStatus
  globalRoles: string[]
  lastLoginAt: string | null
  createdAt: string
}

export type UserDetail = UserSummary & {
  updatedAt: string
  disabledAt: string | null
  disabledBy: string | null
}

function decodeRoles(value: unknown): string[] {
  if (!Array.isArray(value) || value.some((role) => typeof role !== 'string')) throw invalidResponse('globalRoles')
  return value as string[]
}

export const decodeUserSummary: Decoder<UserSummary> = (json) => {
  const object = asObject(json, 'user')
  return {
    id: requiredString(object, 'id'),
    displayName: nullableString(object, 'displayName'),
    email: nullableString(object, 'email'),
    status: decodeStatus(requiredString(object, 'status')),
    globalRoles: decodeRoles(object.globalRoles),
    lastLoginAt: nullableString(object, 'lastLoginAt'),
    createdAt: requiredString(object, 'createdAt'),
  }
}

export const decodeUserDetail: Decoder<UserDetail> = (json) => {
  const object = asObject(json, 'user')
  return {
    ...decodeUserSummary(json),
    updatedAt: requiredString(object, 'updatedAt'),
    disabledAt: nullableString(object, 'disabledAt'),
    disabledBy: nullableString(object, 'disabledBy'),
  }
}

export type UserFilters = {
  id?: string
  email?: string
  displayName?: string
  role?: string
  status?: string
  sort?: string
}

export const userKeys = {
  all: (me: string) => userQueryKey(me, 'admin-users'),
  lists: (me: string) => userQueryKey(me, 'admin-users', 'list'),
  detail: (me: string, userId: string) => userQueryKey(me, 'admin-users', 'detail', userId),
}

export function userList(me: string): ListResource<UserSummary> {
  return { key: userKeys.lists(me), path: '/api/v1/users', decodeItem: decodeUserSummary }
}

const userPath = (userId: string) => `/api/v1/users/${encodeURIComponent(userId)}`

export function fetchUser(requester: Requester, userId: string, signal?: AbortSignal) {
  return requester.request(userPath(userId), { signal, decode: decodeUserDetail })
}

export function replaceGlobalRoles(requester: Requester, userId: string, roles: string[]) {
  return requester.request(`${userPath(userId)}/roles`, { method: 'PUT', body: { roles } })
}

export function changeUserStatus(requester: Requester, userId: string, status: AccountStatus) {
  return requester.request(`${userPath(userId)}/status`, { method: 'PATCH', body: { status } })
}

export function userLabel(user: UserReference) {
  return user.displayName?.trim() || user.id
}

export function formatTime(value: string | null): string {
  if (!value) return 'Never'
  const date = new Date(value)
  return Number.isNaN(date.getTime()) ? value : date.toLocaleString()
}
