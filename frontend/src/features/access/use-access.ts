import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useCallback } from 'react'
import { toRequestError, type RequestError } from '@/api/request-error'
import { useCurrentUser, useSession, userQueryKey } from '@/features/session/session-context'
import { hasPermission, loadGrants, type Grants, type Permission } from './grants'

export type Access =
  | { status: 'loading'; can: (permission: Permission, projectId?: string | null) => false }
  | { status: 'error'; error: RequestError; retry: () => void; can: (permission: Permission, projectId?: string | null) => false }
  | { status: 'ready'; grants: Grants; can: (permission: Permission, projectId?: string | null) => boolean }

const never = () => false as const

export function grantsQueryKey(userId: string) {
  return userQueryKey(userId, 'grants')
}

/**
 * What the signed-in user may do. Until every page of grants has loaded, and after a
 * failed load, nothing is allowed, so protected controls stay hidden.
 */
export function useAccess(): Access {
  const user = useCurrentUser()
  const session = useSession()
  const query = useQuery({
    queryKey: grantsQueryKey(user.id),
    queryFn: ({ signal }) => loadGrants(session, signal),
    staleTime: 30_000,
  })
  const grants = query.data
  const can = useCallback(
    (permission: Permission, projectId: string | null = null) =>
      grants !== undefined && hasPermission(grants, permission, projectId),
    [grants],
  )
  if (query.status === 'pending') return { status: 'loading', can: never }
  if (query.status === 'error') {
    return { status: 'error', error: toRequestError(query.error), retry: () => void query.refetch(), can: never }
  }
  return { status: 'ready', grants: query.data, can }
}

/** After a 403 the user's grants may have changed: read them again. */
export function useRefreshGrants() {
  const queryClient = useQueryClient()
  const user = useCurrentUser()
  return useCallback(() => queryClient.invalidateQueries({ queryKey: grantsQueryKey(user.id) }), [queryClient, user.id])
}
