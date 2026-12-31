import type { Requester } from '@/api/api-client'
import { asObject, invalidResponse, nullableString, pageOf, requiredString, type Page } from '@/api/decoders'
import { MAX_PAGE_SIZE } from '@/api/pagination'

/** The permissions the screens check. The backend decides every request on its own. */
export type Permission =
  | 'MANAGE_USERS_AND_ROLES'
  | 'MANAGE_PROJECTS'
  | 'VIEW_PROJECT'
  | 'MANAGE_PROJECT_METADATA'
  | 'MANAGE_PROJECT_MEMBERS'
  | 'MANAGE_MODEL_CONFIGURATION'
  | 'VIEW_INCIDENT'
  | 'CREATE_INCIDENT'
  | 'MANAGE_TOOL_INTEGRATIONS'
  | 'MANAGE_MCP_CONNECTIONS'
  | 'VIEW_TOOL_REGISTRY'
  | 'VIEW_PROJECT_TOOLS'
  | 'VIEW_DOCUMENTS'
  | 'MANAGE_DOCUMENTS'

export type RoleGrant = { role: string; projectId: string | null }
export type PermissionGrant = { permission: string; scope: string; projectId: string | null }
export type Grants = { roles: RoleGrant[]; permissions: PermissionGrant[] }

/** A user cannot have more grants than this many pages of 100. More means a broken response. */
const MAX_PAGES = 100

const decodeRoleGrant = (json: unknown): RoleGrant => {
  const object = asObject(json, 'role grant')
  return { role: requiredString(object, 'role'), projectId: nullableString(object, 'projectId') }
}

const decodePermissionGrant = (json: unknown): PermissionGrant => {
  const object = asObject(json, 'permission grant')
  return {
    permission: requiredString(object, 'permission'),
    scope: requiredString(object, 'scope'),
    projectId: nullableString(object, 'projectId'),
  }
}

/** Reads page after page until the last one. Any failed page fails the whole read. */
export async function fetchAllPages<T>(fetchPage: (page: number) => Promise<Page<T>>): Promise<T[]> {
  const items: T[] = []
  for (let page = 0; page < MAX_PAGES; page++) {
    const result = await fetchPage(page)
    items.push(...result.content)
    if (page + 1 >= result.totalPages) return items
  }
  throw invalidResponse('too many pages')
}

/** Every role and permission of the signed-in user, from all pages of both lists. */
export async function loadGrants(requester: Requester, signal?: AbortSignal): Promise<Grants> {
  const read = <T,>(path: string, decode: (json: unknown) => T) =>
    fetchAllPages((page) =>
      requester.request(`${path}?page=${page}&size=${MAX_PAGE_SIZE}`, { signal, decode: pageOf(decode) }),
    )
  const [roles, permissions] = await Promise.all([
    read('/api/v1/me/roles', decodeRoleGrant),
    read('/api/v1/me/permissions', decodePermissionGrant),
  ])
  return { roles, permissions }
}

/** Global grants, plus the grants of this one project. Other projects never count. */
export function grantsInProject(grants: Grants, projectId: string | null): Grants {
  const applies = (grant: { projectId: string | null }) => grant.projectId === null || grant.projectId === projectId
  return { roles: grants.roles.filter(applies), permissions: grants.permissions.filter(applies) }
}

export function hasPermission(grants: Grants, permission: Permission, projectId: string | null): boolean {
  return grantsInProject(grants, projectId).permissions.some((grant) => grant.permission === permission)
}

export function hasAnyGrant(grants: Grants): boolean {
  return grants.roles.length > 0 || grants.permissions.length > 0
}
