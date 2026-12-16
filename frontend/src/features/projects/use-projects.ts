import { useQuery } from '@tanstack/react-query'
import { useCurrentUser, useSession } from '@/features/session/session-context'
import { fetchProject, fetchProjects, projectKeys } from './project-api'

/** Active projects the user can switch to: the first 100, which the switcher lists. */
export function useActiveProjects() {
  const user = useCurrentUser()
  const session = useSession()
  return useQuery({
    queryKey: projectKeys.list(user.id, 0, 100),
    queryFn: ({ signal }) => fetchProjects(session, 0, 100, signal),
    select: (page) => page.content.filter((project) => project.status === 'ACTIVE'),
  })
}

export function useProject(projectId: string) {
  const user = useCurrentUser()
  const session = useSession()
  return useQuery({
    queryKey: [...projectKeys.project(user.id, projectId), 'details'],
    queryFn: ({ signal }) => fetchProject(session, projectId, signal),
  })
}

/** Whether the project is known to be active. Asks only when `canView`; false until it knows. */
export function useIsProjectActive(projectId: string | null, canView: boolean) {
  const user = useCurrentUser()
  const session = useSession()
  const project = useQuery({
    queryKey: [...projectKeys.project(user.id, projectId ?? ''), 'details'],
    queryFn: ({ signal }) => fetchProject(session, projectId!, signal),
    enabled: projectId !== null && canView,
  })
  return project.data?.status === 'ACTIVE'
}
