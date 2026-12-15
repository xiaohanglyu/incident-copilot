import { QueryClient, queryOptions, useMutation, useQueryClient, type QueryKey } from '@tanstack/react-query'
import type { ApiClient } from './api-client'
import { pageOf, type Decoder } from './decoders'
import { normalizePageRequest, pageSearchParams } from './pagination'

export function createQueryClient() {
  return new QueryClient({
    defaultOptions: {
      // Screens offer a retry button instead, so a failure shows at once.
      queries: { retry: false, refetchOnWindowFocus: false },
      // A write is sent once. Only the user decides to send it again.
      mutations: { retry: false },
    },
  })
}

export type ListQuery = {
  /** Whose data this is, such as a user or project ID. Keeps their cache entries apart. */
  scope?: string | null
  filters?: Record<string, string | undefined>
  page?: number
  size?: number
}

/**
 * The cache key for one page of a list. Scope, filters and page all take part, so two
 * different lists never share an entry. Empty filters are dropped and the rest sorted,
 * so the same request always has the same key.
 */
export function listQueryKey(path: string, { scope = null, filters = {}, page, size }: ListQuery = {}) {
  const pageRequest = normalizePageRequest(page, size)
  const usedFilters = Object.fromEntries(
    Object.entries(filters)
      .filter(([, value]) => value !== undefined && value !== '')
      .sort(([left], [right]) => left.localeCompare(right)),
  )
  return ['api', path, { scope, filters: usedFilters, page: pageRequest.page, size: pageRequest.size }] as const
}

export function listQueryOptions<T>(client: ApiClient, path: string, decodeItem: Decoder<T>, query: ListQuery = {}) {
  const pageRequest = normalizePageRequest(query.page, query.size)
  return queryOptions({
    queryKey: listQueryKey(path, query),
    queryFn: ({ signal }) =>
      client.request(`${path}?${pageSearchParams(pageRequest, query.filters)}`, {
        signal,
        decode: pageOf(decodeItem),
      }),
  })
}

/** Every cache entry under a path, whatever its scope, filters or page. */
export function pathQueryKey(path: string): QueryKey {
  return ['api', path]
}

/** A write that refreshes the queries it affects once it succeeds. It never retries. */
export function useApiMutation<TVariables, TResult>({
  mutationFn,
  invalidates,
}: {
  mutationFn: (variables: TVariables) => Promise<TResult>
  invalidates: (variables: TVariables, result: TResult) => QueryKey[]
}) {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn,
    retry: false,
    onSuccess: (result, variables) =>
      Promise.all(invalidates(variables, result).map((queryKey) => queryClient.invalidateQueries({ queryKey }))),
  })
}
