import { useQuery } from '@tanstack/react-query'
import { listQueryOptions } from '@/api/queries'
import { useCurrentUser, useSession } from '@/features/session/session-context'
import { fetchProject, projectKeys, projectList } from './project-api'

/** Active projects the user can switch to: the first 100, which the switcher lists. */
export function useActiveProjects() {
  const user = useCurrentUser()
  const session = useSession()
  return useQuery({
    ...listQueryOptions(session, projectList(user.id), { page: 0, size: 100 }),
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
