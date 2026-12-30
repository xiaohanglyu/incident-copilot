import { useQuery } from '@tanstack/react-query'
import { useState } from 'react'
import { Link } from 'react-router'
import { DEFAULT_PAGE_SIZE } from '@/api/pagination'
import { listQueryOptions } from '@/api/queries'
import { toRequestError } from '@/api/request-error'
import { PaginationControls } from '@/components/pagination-controls'
import { ErrorState, LoadingState } from '@/components/states'
import { useCurrentUser, useSession } from '@/features/session/session-context'
import { userLabel } from '@/features/users/user-api'
import { formatDateTime } from '@/lib/utils'
import { versionList, type KnowledgeDocument } from './knowledge-api'

/** Every publication of the document, newest first. */
export function DocumentVersionList({ projectId, document }: { projectId: string; document: KnowledgeDocument }) {
  const session = useSession()
  const user = useCurrentUser()
  const [page, setPage] = useState(0)
  const versions = useQuery(
    listQueryOptions(session, versionList(user.id, projectId, document.id), { page, size: DEFAULT_PAGE_SIZE }),
  )
  const error = versions.status === 'error' ? toRequestError(versions.error) : null

  return (
    <section aria-label="Version history" className="flex min-w-0 flex-col gap-3 rounded-lg border bg-white p-4">
      <h3 className="text-lg font-semibold">Version history</h3>
      {versions.status === 'pending' && <LoadingState label="Loading versions…" />}
      {error && <ErrorState error={error} onRetry={error.isRetryable ? () => void versions.refetch() : undefined} />}
      {versions.data && (
        <ul className="flex min-w-0 flex-col divide-y">
          {versions.data.content.map((version) => (
            <li key={version.id} className="flex min-w-0 flex-col gap-1 py-2">
              <Link
                to={`/projects/${projectId}/knowledge/documents/${document.id}/versions/${version.id}`}
                className="font-medium [overflow-wrap:anywhere] hover:underline"
              >
                v{version.versionNumber} · {version.title}
              </Link>
              <p className="text-sm text-muted-foreground [overflow-wrap:anywhere]">
                {version.id === document.currentVersionId && 'Current · '}
                {userLabel(version.publishedBy)} · {formatDateTime(version.publishedAt)}
              </p>
            </li>
          ))}
        </ul>
      )}
      {versions.data && (versions.data.totalPages > 1 || page > 0) && (
        <PaginationControls page={page} totalPages={versions.data.totalPages} onPageChange={setPage} />
      )}
    </section>
  )
}
