import { QueryClient, infiniteQueryOptions, queryOptions, useMutation, useQueryClient, type QueryKey } from '@tanstack/react-query'
import type { Requester } from './api-client'
import { pageOf, type Decoder, type Page } from './decoders'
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

export type ListFilters = Record<string, string | undefined>

/** What to ask a list for. Missing or out-of-range values fall back as the backend would. */
export type ListQuery = {
  filters?: ListFilters
  page?: number
  size?: number
}

/** A list query as it is cached and sent: blank filters dropped, the rest sorted by name. */
export type ListRequest = {
  filters: Record<string, string>
  page: number
  size: number
}

/**
 * A paginated list, as a feature module defines it. `key` names the resource and whose data
 * it is (user, project); every filter and page of the list is cached under it, so
 * invalidating `key` refreshes them all and nothing outside it.
 */
export type ListResource<T> = {
  key: QueryKey
  path: string
  decodeItem: Decoder<T>
}

export function normalizeListQuery({ filters = {}, page, size }: ListQuery = {}): ListRequest {
  const pageRequest = normalizePageRequest(page, size)
  const usedFilters = Object.fromEntries(
    Object.entries(filters)
      .filter((entry): entry is [string, string] => entry[1] !== undefined && entry[1] !== '')
      .sort(([left], [right]) => left.localeCompare(right)),
  )
  return { filters: usedFilters, page: pageRequest.page, size: pageRequest.size }
}

/**
 * The cache key for one page of a list. Filters and page take part, so different requests
 * never share an entry, and the same request always has the same key.
 */
export function listQueryKey(listKey: QueryKey, query: ListQuery = {}) {
  return [...listKey, normalizeListQuery(query)] as const
}

/** One page of the list, requested with exactly the values its cache key holds. */
export function fetchListPage<T>(
  client: Requester,
  list: Pick<ListResource<T>, 'path' | 'decodeItem'>,
  query: ListQuery = {},
  signal?: AbortSignal,
) {
  const request = normalizeListQuery(query)
  return client.request(`${list.path}?${pageSearchParams(request, request.filters)}`, {
    signal,
    decode: pageOf(list.decodeItem),
  })
}

export function listQueryOptions<T>(client: Requester, list: ListResource<T>, query: ListQuery = {}) {
  const request = normalizeListQuery(query)
  return queryOptions({
    queryKey: [...list.key, request],
    queryFn: ({ signal }) => fetchListPage(client, list, request, signal),
  })
}

/**
 * Every page loaded so far, in one cache entry per filters and page size. Pages are
 * zero-based; `fetchNextPage` loads the page after the last one.
 */
export function infiniteListQueryOptions<T>(client: Requester, list: ListResource<T>, query: Omit<ListQuery, 'page'> = {}) {
  const { filters, size } = normalizeListQuery(query)
  return infiniteQueryOptions({
    queryKey: [...list.key, { filters, size }],
    queryFn: ({ pageParam, signal }) => fetchListPage(client, list, { filters, page: pageParam, size }, signal),
    initialPageParam: 0,
    getNextPageParam: (last: Page<T>) => (last.page + 1 < last.totalPages ? last.page + 1 : undefined),
  })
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
