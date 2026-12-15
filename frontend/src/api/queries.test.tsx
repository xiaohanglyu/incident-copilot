import { QueryClientProvider, useQuery } from '@tanstack/react-query'
import { act, render, renderHook, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import type { ReactNode } from 'react'
import { describe, expect, it } from 'vitest'
import { QueryStates } from '@/components/query-states'
import { apiError, csrf, fakeFetch, json } from '@/test/fake-fetch'
import { ApiClient } from './api-client'
import { asObject, requiredString } from './decoders'
import { createQueryClient, listQueryKey, listQueryOptions, pathQueryKey, useApiMutation } from './queries'

const decodeName = (item: unknown) => requiredString(asObject(item, 'item'), 'name')
const page = (names: string[], pageNumber = 0) =>
  json({ content: names.map((name) => ({ name })), page: pageNumber, size: 10, totalElements: names.length, totalPages: 1 })

function wrapperFor(queryClient = createQueryClient()) {
  return ({ children }: { children: ReactNode }) => <QueryClientProvider client={queryClient}>{children}</QueryClientProvider>
}

describe('listQueryKey', () => {
  it('gives different scopes, filters and pages different cache entries', () => {
    const keys = [
      listQueryKey('/api/v1/users'),
      listQueryKey('/api/v1/users', { scope: 'project-a' }),
      listQueryKey('/api/v1/users', { scope: 'project-b' }),
      listQueryKey('/api/v1/users', { filters: { status: 'ACTIVE' } }),
      listQueryKey('/api/v1/users', { filters: { status: 'DISABLED' } }),
      listQueryKey('/api/v1/users', { page: 1 }),
      listQueryKey('/api/v1/users', { size: 20 }),
      listQueryKey('/api/v1/projects'),
    ].map((key) => JSON.stringify(key))

    expect(new Set(keys).size).toBe(keys.length)
  })

  it('gives the same request the same key', () => {
    expect(listQueryKey('/api/v1/users', { filters: { status: 'ACTIVE', role: 'ADMIN', email: '' } })).toEqual(
      listQueryKey('/api/v1/users', { filters: { role: 'ADMIN', status: 'ACTIVE' }, page: 0, size: 10 }),
    )
  })

  it('keys out-of-range page requests by the page actually requested', () => {
    expect(listQueryKey('/api/v1/users', { page: -1, size: 500 })).toEqual(
      listQueryKey('/api/v1/users', { page: 0, size: 100 }),
    )
  })
})

describe('listQueryOptions', () => {
  it('requests the page, size and filters of its key', async () => {
    const { fetch, mock } = fakeFetch({ '/api/v1/users': [page(['Alice'])] })
    const client = new ApiClient(fetch)

    const { result } = renderHook(
      () => useQuery(listQueryOptions(client, '/api/v1/users', decodeName, { page: 2, size: 5, filters: { status: 'ACTIVE' } })),
      { wrapper: wrapperFor() },
    )

    await waitFor(() => expect(result.current.isSuccess).toBe(true))
    expect(String(mock.mock.calls[0]![0])).toBe('/api/v1/users?page=2&size=5&status=ACTIVE')
    expect(result.current.data!.content).toEqual(['Alice'])
  })

  it('keeps each scope in its own cache entry', async () => {
    const { fetch } = fakeFetch({ '/api/v1/members': [page(['Alice']), page(['Bob'])] })
    const client = new ApiClient(fetch)
    const queryClient = createQueryClient()

    await queryClient.fetchQuery(listQueryOptions(client, '/api/v1/members', decodeName, { scope: 'project-a' }))
    await queryClient.fetchQuery(listQueryOptions(client, '/api/v1/members', decodeName, { scope: 'project-b' }))

    expect(queryClient.getQueryData(listQueryKey('/api/v1/members', { scope: 'project-a' }))).toMatchObject({ content: ['Alice'] })
    expect(queryClient.getQueryData(listQueryKey('/api/v1/members', { scope: 'project-b' }))).toMatchObject({ content: ['Bob'] })
  })

  it('recovers from a failed read when the user retries', async () => {
    const { fetch } = fakeFetch({
      '/api/v1/users': [apiError(503, 'SERVICE_UNAVAILABLE', 'Try later.'), page(['Alice'])],
    })
    const client = new ApiClient(fetch)
    function Users() {
      const query = useQuery(listQueryOptions(client, '/api/v1/users', decodeName))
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
        projects: useQuery(listQueryOptions(client, '/api/v1/projects', decodeName)),
        create: useApiMutation({
          mutationFn: (name: string) => client.request('/api/v1/projects', { method: 'POST', body: { name }, decode: decodeName }),
          invalidates: () => [pathQueryKey('/api/v1/projects')],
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
        projects: useQuery(listQueryOptions(client, '/api/v1/projects', decodeName)),
        create: useApiMutation({
          mutationFn: () => client.request('/api/v1/projects', { method: 'POST', body: {} }),
          invalidates: () => [pathQueryKey('/api/v1/projects')],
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
