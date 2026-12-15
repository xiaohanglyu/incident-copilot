import { useQueryClient } from '@tanstack/react-query'
import { useEffect } from 'react'
import { Outlet, useParams } from 'react-router'
import { RequirePermission } from '@/features/access/access-denied'
import { useCurrentUser } from '@/features/session/session-context'
import { projectKeys } from './project-api'

/**
 * Everything under /projects/:projectId. Grants apply for this project only. Leaving it
 * cancels its requests and drops its data, so nothing from the previous project shows,
 * and late responses for it land nowhere.
 */
export function ProjectLayout() {
  const projectId = useParams().projectId!
  const user = useCurrentUser()
  const queryClient = useQueryClient()

  useEffect(() => {
    const key = projectKeys.project(user.id, projectId)
    return () => {
      void queryClient.cancelQueries({ queryKey: key })
      queryClient.removeQueries({ queryKey: key })
    }
  }, [queryClient, user.id, projectId])

  return (
    <RequirePermission permission="VIEW_PROJECT" projectId={projectId}>
      <Outlet key={projectId} />
    </RequirePermission>
  )
}
