import type { UseQueryResult } from '@tanstack/react-query'
import type { ReactNode } from 'react'
import { toRequestError } from '@/api/request-error'
import { EmptyState, ErrorState, LoadingState } from './states'

/**
 * The four states of a read: loading, failed, empty and loaded. A failure that a retry
 * can fix gets a retry button.
 */
export function QueryStates<T>({
  query,
  isEmpty,
  emptyTitle,
  loadingLabel,
  children,
}: {
  query: Pick<UseQueryResult<T>, 'status' | 'data' | 'error' | 'refetch'>
  isEmpty: (data: T) => boolean
  emptyTitle: string
  loadingLabel?: string
  children: (data: T) => ReactNode
}) {
  if (query.status === 'pending') return <LoadingState label={loadingLabel} />
  if (query.status === 'error') {
    const error = toRequestError(query.error)
    return <ErrorState error={error} onRetry={error.isRetryable ? () => void query.refetch() : undefined} />
  }
  const data = query.data as T
  if (isEmpty(data)) return <EmptyState title={emptyTitle} />
  return <>{children(data)}</>
}
