import { useInfiniteQuery } from '@tanstack/react-query'
import { infiniteListQueryOptions } from '@/api/queries'
import { useCurrentUser, useSession } from '@/features/session/session-context'
import { messageList, type InvestigationMessage } from './investigation-api'

export const MESSAGES_PAGE_SIZE = 20

/**
 * The session's messages, oldest first. The newest page loads first; `loadOlder` adds
 * the page before it above.
 */
export function useInvestigationMessages(projectId: string, incidentId: string, sessionId: string) {
  const session = useSession()
  const user = useCurrentUser()
  const query = useInfiniteQuery(
    infiniteListQueryOptions(session, messageList(user.id, projectId, incidentId, sessionId), { size: MESSAGES_PAGE_SIZE }),
  )

  const byId = new Map<string, InvestigationMessage>()
  for (const page of query.data?.pages ?? []) {
    for (const message of page.content) byId.set(message.id, message)
  }
  const messages = [...byId.values()].sort((first, second) => first.sequence - second.sequence)

  return {
    status: query.status,
    error: query.error,
    messages,
    hasOlder: query.hasNextPage,
    isLoadingOlder: query.isFetchingNextPage,
    loadOlder: () => void query.fetchNextPage(),
    refetch: () => void query.refetch(),
  }
}
