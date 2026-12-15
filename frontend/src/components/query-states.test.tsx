import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it, vi } from 'vitest'
import { RequestError } from '@/api/request-error'
import { QueryStates } from './query-states'

type Query = Parameters<typeof QueryStates<string[]>>[0]['query']

function renderStates(query: Partial<Query>) {
  const refetch = vi.fn()
  render(
    <QueryStates
      query={{ status: 'success', data: undefined, error: null, refetch, ...query } as Query}
      isEmpty={(data) => data.length === 0}
      emptyTitle="No incidents yet"
      loadingLabel="Loading incidents…"
    >
      {(data) => <ul>{data.map((item) => <li key={item}>{item}</li>)}</ul>}
    </QueryStates>,
  )
  return refetch
}

describe('QueryStates', () => {
  it('shows a loading status while pending', () => {
    renderStates({ status: 'pending' })

    expect(screen.getByRole('status')).toHaveTextContent('Loading incidents…')
  })

  it('shows the empty state when there is nothing to list', () => {
    renderStates({ status: 'success', data: [] })

    expect(screen.getByText('No incidents yet')).toBeInTheDocument()
  })

  it('shows the data once loaded', () => {
    renderStates({ status: 'success', data: ['INC-1', 'INC-2'] })

    expect(screen.getAllByRole('listitem').map((item) => item.textContent)).toEqual(['INC-1', 'INC-2'])
  })

  it('shows the error with its request ID and retries on request', async () => {
    const refetch = renderStates({
      status: 'error',
      error: new RequestError('http', 'The server failed.', { status: 500, requestId: 'req-7' }),
    })

    expect(screen.getByRole('alert')).toHaveTextContent('The server failed.')
    expect(screen.getByRole('alert')).toHaveTextContent('Request ID: req-7')
    await userEvent.click(screen.getByRole('button', { name: 'Try again' }))
    expect(refetch).toHaveBeenCalledOnce()
  })

  it('offers no retry when retrying cannot help', () => {
    renderStates({ status: 'error', error: new RequestError('forbidden', 'Not allowed.', { status: 403 }) })

    expect(screen.getByRole('alert')).toHaveTextContent('Not allowed.')
    expect(screen.queryByRole('button', { name: 'Try again' })).not.toBeInTheDocument()
  })
})
