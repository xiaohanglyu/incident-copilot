import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it, vi } from 'vitest'
import { PaginationControls } from './pagination-controls'

function renderControls(page: number, totalPages: number) {
  const onPageChange = vi.fn()
  render(<PaginationControls page={page} totalPages={totalPages} onPageChange={onPageChange} />)
  return {
    onPageChange,
    previous: screen.getByRole('button', { name: 'Previous' }),
    next: screen.getByRole('button', { name: 'Next' }),
  }
}

describe('PaginationControls', () => {
  it('disables Previous on the first page', async () => {
    const { previous, next, onPageChange } = renderControls(0, 3)

    expect(screen.getByText('Page 1 of 3')).toBeInTheDocument()
    expect(previous).toBeDisabled()
    await userEvent.click(next)
    expect(onPageChange).toHaveBeenCalledWith(1)
  })

  it('disables Next on the last page', async () => {
    const { previous, next, onPageChange } = renderControls(2, 3)

    expect(next).toBeDisabled()
    await userEvent.click(previous)
    expect(onPageChange).toHaveBeenCalledWith(1)
  })

  it('disables both for an empty list', () => {
    const { previous, next } = renderControls(0, 0)

    expect(screen.getByText('Page 1 of 1')).toBeInTheDocument()
    expect(previous).toBeDisabled()
    expect(next).toBeDisabled()
  })

  it('lets a page past the end go back', () => {
    const { previous, next } = renderControls(5, 2)

    expect(screen.getByText('Page 2 of 2')).toBeInTheDocument()
    expect(previous).toBeEnabled()
    expect(next).toBeDisabled()
  })
})
