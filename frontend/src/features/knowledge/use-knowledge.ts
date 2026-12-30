import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { toRequestError } from '@/api/request-error'
import { useRefreshGrants } from '@/features/access/use-access'
import { useCurrentUser, useSession } from '@/features/session/session-context'
import { fetchDocument, fetchKnowledgeBases, knowledgeKeys } from './knowledge-api'

/** Every knowledge base in the project, by name. */
export function useKnowledgeBases(projectId: string) {
  const session = useSession()
  const user = useCurrentUser()
  return useQuery({
    queryKey: knowledgeKeys.knowledgeBases(user.id, projectId),
    queryFn: ({ signal }) => fetchKnowledgeBases(session, projectId, signal),
  })
}

/** The document as the user may see it. */
export function useDocument(projectId: string, documentId: string, isEnabled = true) {
  const session = useSession()
  const user = useCurrentUser()
  return useQuery({
    queryKey: knowledgeKeys.document(user.id, projectId, documentId),
    queryFn: ({ signal }) => fetchDocument(session, projectId, documentId, signal),
    enabled: isEnabled,
  })
}

/** Refreshes the bases, with their document counts, and the document lists. */
export function useRefreshKnowledgeLists(projectId: string) {
  const queryClient = useQueryClient()
  const user = useCurrentUser()
  return () =>
    Promise.all([
      queryClient.invalidateQueries({ queryKey: knowledgeKeys.knowledgeBases(user.id, projectId) }),
      queryClient.invalidateQueries({ queryKey: knowledgeKeys.documentLists(user.id, projectId) }),
    ])
}

/** A knowledge write, sent once. The lists refresh after it; a 403 reads the user's grants again. */
export function useKnowledgeChange<TResult, TVariables = void>(
  projectId: string,
  change: (variables: TVariables) => Promise<TResult>,
  onDone: (result: TResult, variables: TVariables) => void,
) {
  const refreshLists = useRefreshKnowledgeLists(projectId)
  const refreshGrants = useRefreshGrants()
  return useMutation({
    mutationFn: change,
    retry: false,
    onSuccess: (result, variables) => {
      onDone(result, variables)
      void refreshLists()
    },
    onError: (error) => {
      if (toRequestError(error).kind === 'forbidden') void refreshGrants()
    },
  })
}
