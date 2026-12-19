import { render, screen } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import { EmptyState, ErrorState, LoadingState } from './states'
import { StatusBadge } from './status-badge'

describe('shared states', () => {
  it('announces loading as a status', () => {
    render(<LoadingState />)

    expect(screen.getByRole('status')).toHaveTextContent('Loading…')
  })

  it('shows an empty title with its explanation', () => {
    render(<EmptyState title="No incidents yet">Incidents appear here.</EmptyState>)

    expect(screen.getByText('No incidents yet')).toBeInTheDocument()
    expect(screen.getByText('Incidents appear here.')).toBeInTheDocument()
  })

  it('shows an error without a retry button when no retry is offered', () => {
    render(<ErrorState error={{ message: 'Failed.', requestId: undefined }} />)

    expect(screen.getByRole('alert')).toHaveTextContent('Failed.')
    expect(screen.getByRole('alert')).not.toHaveTextContent('Request ID')
    expect(screen.queryByRole('button')).not.toBeInTheDocument()
  })

  it('names a status in words, not color alone', () => {
    render(<StatusBadge tone="danger">Failed</StatusBadge>)

    expect(screen.getByText('Failed')).toBeVisible()
  })
})
