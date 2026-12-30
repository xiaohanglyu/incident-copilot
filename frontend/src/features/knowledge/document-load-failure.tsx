import { Link } from 'react-router'
import type { RequestError } from '@/api/request-error'
import { EmptyState, ErrorState } from '@/components/states'
import { AccessDenied } from '@/features/access/access-denied'

/** Why a document, its draft or one of its versions could not be shown. */
export function DocumentLoadFailure({
  projectId,
  error,
  onRetry,
}: {
  projectId: string
  error: RequestError
  onRetry: () => void
}) {
  if (error.kind === 'forbidden') return <AccessDenied />

  if (error.status === 404) {
    return (
      <EmptyState title="Document not found">
        It may have been deleted, or the link may be wrong.{' '}
        <Link className="underline" to={`/projects/${projectId}/knowledge`}>
          Back to Knowledge
        </Link>
      </EmptyState>
    )
  }
  return <ErrorState error={error} onRetry={error.isRetryable ? onRetry : undefined} />
}
