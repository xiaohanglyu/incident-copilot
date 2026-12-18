import { QueryClientProvider, useInfiniteQuery, useQuery } from '@tanstack/react-query'
import { act, render, renderHook, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import type { ReactNode } from 'react'
import { describe, expect, it } from 'vitest'
import { QueryStates } from '@/components/query-states'
import { apiError, csrf, fakeFetch, json } from '@/test/fake-fetch'
import { ApiClient } from './api-client'
import { asObject, requiredString } from './decoders'
import {
  createQueryClient,
  infiniteListQueryOptions,
  listQueryKey,
  listQueryOptions,
  useApiMutation,
  type ListResource,
} from './queries'

const decodeName = (item: unknown) => requiredString(asObject(item, 'item'), 'name')
const page = (names: string[], pageNumber = 0) =>
  json({ content: names.map((name) => ({ name })), page: pageNumber, size: 10, totalElements: names.length, totalPages: 1 })

function wrapperFor(queryClient = createQueryClient()) {
  return ({ children }: { children: ReactNode }) => <QueryClientProvider client={queryClient}>{children}</QueryClientProvider>
}

const USERS: ListResource<string> = { key: ['user', 'me', 'users'], path: '/api/v1/users', decodeItem: decodeName }
const PROJECTS: ListResource<string> = { key: ['user', 'me', 'projects'], path: '/api/v1/projects', decodeItem: decodeName }

describe('listQueryKey', () => {
  it('gives different filters, pages and page sizes different cache entries', () => {
    const keys = [
      listQueryKey(USERS.key),
      listQueryKey(USERS.key, { filters: { status: 'ACTIVE' } }),
      listQueryKey(USERS.key, { filters: { status: 'DISABLED' } }),
      listQueryKey(USERS.key, { filters: { status: 'ACTIVE', role: 'ADMIN' } }),
      listQueryKey(USERS.key, { page: 1 }),
      listQueryKey(USERS.key, { size: 20 }),
      listQueryKey(PROJECTS.key),
    ].map((key) => JSON.stringify(key))

    expect(new Set(keys).size).toBe(keys.length)
  })

  it('gives the same request the same key, whatever the filter order', () => {
    expect(listQueryKey(USERS.key, { filters: { status: 'ACTIVE', role: 'ADMIN', email: '' } })).toEqual(
      listQueryKey(USERS.key, { filters: { role: 'ADMIN', status: 'ACTIVE', id: undefined }, page: 0, size: 10 }),
    )
  })

  it('keys out-of-range page requests by the page actually requested', () => {
    expect(listQueryKey(USERS.key, { page: -1, size: 500 })).toEqual(listQueryKey(USERS.key, { page: 0, size: 100 }))
  })

  it('sits under the list key, so invalidating the list reaches every filter and page', () => {
    expect(listQueryKey(USERS.key, { filters: { status: 'ACTIVE' }, page: 3 }).slice(0, USERS.key.length)).toEqual(USERS.key)
  })
})

describe('listQueryOptions', () => {
  it('requests the page, size and filters of its key', async () => {
    const { fetch, mock } = fakeFetch({ '/api/v1/users': [page(['Alice'])] })
    const client = new ApiClient(fetch)

    const { result } = renderHook(
      () => useQuery(listQueryOptions(client, USERS, { page: 2, size: 5, filters: { status: 'ACTIVE', email: '' } })),
      { wrapper: wrapperFor() },
    )

    await waitFor(() => expect(result.current.isSuccess).toBe(true))
    expect(String(mock.mock.calls[0]![0])).toBe('/api/v1/users?page=2&size=5&status=ACTIVE')
    expect(result.current.data!.content).toEqual(['Alice'])
  })

  it('sends the clamped page and size that its key holds', async () => {
    const { fetch, mock } = fakeFetch({ '/api/v1/users': [page(['Alice'])] })
    const queryClient = createQueryClient()

    await queryClient.fetchQuery(listQueryOptions(new ApiClient(fetch), USERS, { page: -1, size: 500 }))

    expect(String(mock.mock.calls[0]![0])).toBe('/api/v1/users?page=0&size=100')
    expect(queryClient.getQueryData(listQueryKey(USERS.key, { page: 0, size: 100 }))).toMatchObject({ content: ['Alice'] })
  })

  it('reuses one cache entry for equivalent filters in a different order', async () => {
    const { fetch, callsTo } = fakeFetch({ '/api/v1/users': [page(['Alice'])] })
    const client = new ApiClient(fetch)
    const queryClient = createQueryClient()

    await queryClient.fetchQuery({ ...listQueryOptions(client, USERS, { filters: { status: 'ACTIVE', role: 'ADMIN' } }), staleTime: Infinity })
    const again = await queryClient.fetchQuery({
      ...listQueryOptions(client, USERS, { filters: { role: 'ADMIN', status: 'ACTIVE', email: '' } }),
      staleTime: Infinity,
    })

    expect(again.content).toEqual(['Alice'])
    expect(callsTo('/api/v1/users')).toHaveLength(1)
  })

  it('keeps each list key in its own cache entry', async () => {
    const { fetch } = fakeFetch({ '/api/v1/members': [page(['Alice']), page(['Bob'])] })
    const client = new ApiClient(fetch)
    const queryClient = createQueryClient()
    const membersOf = (projectId: string): ListResource<string> => ({ key: ['project', projectId, 'members'], path: '/api/v1/members', decodeItem: decodeName })

    await queryClient.fetchQuery(listQueryOptions(client, membersOf('project-a')))
    await queryClient.fetchQuery(listQueryOptions(client, membersOf('project-b')))

    expect(queryClient.getQueryData(listQueryKey(membersOf('project-a').key))).toMatchObject({ content: ['Alice'] })
    expect(queryClient.getQueryData(listQueryKey(membersOf('project-b').key))).toMatchObject({ content: ['Bob'] })
  })

  it('recovers from a failed read when the user retries', async () => {
    const { fetch } = fakeFetch({
      '/api/v1/users': [apiError(503, 'SERVICE_UNAVAILABLE', 'Try later.'), page(['Alice'])],
    })
    const client = new ApiClient(fetch)
    function Users() {
      const query = useQuery(listQueryOptions(client, USERS))
      return (
        <QueryStates query={query} isEmpty={(data) => data.content.length === 0} emptyTitle="No users">
          {(data) => <p>{data.content.join(', ')}</p>}
        </QueryStates>
      )
    }
    render(<Users />, { wrapper: wrapperFor() })

    expect(await screen.findByRole('alert')).toHaveTextContent('Try later.')
    await userEvent.click(screen.getByRole('button', { name: 'Try again' }))

    expect(await screen.findByText('Alice')).toBeInTheDocument()
  })
})

describe('infiniteListQueryOptions', () => {
  const pageOfTwo = (names: string[], pageNumber: number) =>
    json({ content: names.map((name) => ({ name })), page: pageNumber, size: 2, totalElements: 4, totalPages: 2 })

  it('adds each next page to the same cache entry for that list and page size', async () => {
    const { fetch, mock } = fakeFetch({ '/api/v1/users': [pageOfTwo(['Dan', 'Cid'], 0), pageOfTwo(['Bob', 'Ann'], 1)] })
    const client = new ApiClient(fetch)
    const queryClient = createQueryClient()
    const options = infiniteListQueryOptions(client, USERS, { size: 2 })
    const { result } = renderHook(() => useInfiniteQuery(options), { wrapper: wrapperFor(queryClient) })
    await waitFor(() => expect(result.current.hasNextPage).toBe(true))

    await act(() => result.current.fetchNextPage())

    expect(mock.mock.calls.map(([url]) => String(url))).toEqual(['/api/v1/users?page=0&size=2', '/api/v1/users?page=1&size=2'])
    expect(queryClient.getQueryData(options.queryKey)?.pages.map((loaded) => loaded.content)).toEqual([
      ['Dan', 'Cid'],
      ['Bob', 'Ann'],
    ])
    expect(queryClient.getQueryCache().findAll({ queryKey: USERS.key })).toHaveLength(1)
  })

  it('keeps another page size in its own cache entry', () => {
    const client = new ApiClient(fakeFetch({}).fetch)

    expect(infiniteListQueryOptions(client, USERS, { size: 2 }).queryKey).not.toEqual(
      infiniteListQueryOptions(client, USERS, { size: 20 }).queryKey,
    )
  })
})

describe('useApiMutation', () => {
  it('refreshes the affected queries after a successful write', async () => {
    const { fetch, callsTo } = fakeFetch({
      '/api/v1/projects': [page(['Old']), json({ name: 'New' }, 201), page(['Old', 'New'])],
      '/api/v1/csrf': [csrf()],
    })
    const client = new ApiClient(fetch)
    const wrapper = wrapperFor()
    const { result } = renderHook(
      () => ({
        projects: useQuery(listQueryOptions(client, PROJECTS)),
        create: useApiMutation({
          mutationFn: (name: string) => client.request('/api/v1/projects', { method: 'POST', body: { name }, decode: decodeName }),
          invalidates: () => [PROJECTS.key],
        }),
      }),
      { wrapper },
    )
    await waitFor(() => expect(result.current.projects.data?.content).toEqual(['Old']))

    await act(() => result.current.create.mutateAsync('New'))

    await waitFor(() => expect(result.current.projects.data?.content).toEqual(['Old', 'New']))
    expect(callsTo('/api/v1/projects').map(([, init]) => init?.method)).toEqual(['GET', 'POST', 'GET'])
  })

  it('leaves the cache alone and does not resend when the write fails', async () => {
    const { fetch, callsTo } = fakeFetch({
      '/api/v1/projects': [page(['Old']), apiError(500, 'INTERNAL_ERROR', 'Boom')],
      '/api/v1/csrf': [csrf()],
    })
    const client = new ApiClient(fetch)
    const { result } = renderHook(
      () => ({
        projects: useQuery(listQueryOptions(client, PROJECTS)),
        create: useApiMutation({
          mutationFn: () => client.request('/api/v1/projects', { method: 'POST', body: {} }),
          invalidates: () => [PROJECTS.key],
        }),
      }),
      { wrapper: wrapperFor() },
    )
    await waitFor(() => expect(result.current.projects.isSuccess).toBe(true))

    await act(() => result.current.create.mutateAsync().catch(() => {}))

    await waitFor(() => expect(result.current.create.isError).toBe(true))
    expect(callsTo('/api/v1/projects').map(([, init]) => init?.method)).toEqual(['GET', 'POST'])
  })
})
