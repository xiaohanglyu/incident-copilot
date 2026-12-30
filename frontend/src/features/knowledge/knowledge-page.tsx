import { useQuery } from '@tanstack/react-query'
import { Pencil, Plus, Trash2 } from 'lucide-react'
import { useState } from 'react'
import { Link, useParams, useSearchParams } from 'react-router'
import { DEFAULT_PAGE_SIZE } from '@/api/pagination'
import { listQueryOptions } from '@/api/queries'
import { toRequestError } from '@/api/request-error'
import { PaginationControls } from '@/components/pagination-controls'
import { EmptyState, ErrorState, LoadingState } from '@/components/states'
import { Button } from '@/components/ui/button'
import { AccessDenied, RequirePermission } from '@/features/access/access-denied'
import { useAccess } from '@/features/access/use-access'
import { formatDateTime } from '@/features/incidents/incident-labels'
import { useCurrentUser, useSession } from '@/features/session/session-context'
import { cn } from '@/lib/utils'
import { documentList, type DocumentSummary, type KnowledgeBase } from './knowledge-api'
import { DeleteKnowledgeBaseDialog, KnowledgeBaseSettingsDialog } from './knowledge-base-dialogs'
import { AiRetrievalOffBadge, documentCountLabel, DocumentStatusBadges, documentTypeLabel } from './knowledge-labels'
import { useKnowledgeBases } from './use-knowledge'

export function KnowledgePage() {
  const projectId = useParams().projectId!
  return (
    <RequirePermission permission="VIEW_DOCUMENTS" projectId={projectId}>
      <Knowledge projectId={projectId} />
    </RequirePermission>
  )
}

type OpenDialog = { kind: 'create' } | { kind: 'edit' | 'delete'; knowledgeBase: KnowledgeBase }

/**
 * The project's bases, and the documents of the chosen one or of all. The choice is in the
 * URL. Readers see published documents and nothing to change.
 */
function Knowledge({ projectId }: { projectId: string }) {
  const [searchParams, setSearchParams] = useSearchParams()
  const [dialog, setDialog] = useState<OpenDialog | null>(null)
  const knowledgeBases = useKnowledgeBases(projectId)
  const canManage = useAccess().can('MANAGE_DOCUMENTS', projectId)
  const selectedId = searchParams.get('knowledgeBaseId')

  if (knowledgeBases.status === 'pending') return <LoadingState label="Loading knowledge bases…" />
  if (knowledgeBases.status === 'error') {
    const error = toRequestError(knowledgeBases.error)
    if (error.kind === 'forbidden') return <AccessDenied />
    return <ErrorState error={error} onRetry={error.isRetryable ? () => void knowledgeBases.refetch() : undefined} />
  }

  const selected = knowledgeBases.data.find((knowledgeBase) => knowledgeBase.id === selectedId)
  const isEmpty = knowledgeBases.data.length === 0
  const newDocumentPath = `/projects/${projectId}/knowledge/documents/new${selected ? `?knowledgeBaseId=${selected.id}` : ''}`

  return (
    <div className="flex min-w-0 flex-col gap-4">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <h2 className="text-xl font-semibold">Knowledge</h2>
        {canManage && (
          <div className="flex flex-wrap gap-2">
            <Button variant={isEmpty ? 'default' : 'outline'} onClick={() => setDialog({ kind: 'create' })}>
              <Plus aria-hidden="true" />
              New Knowledge Base
            </Button>
            {!isEmpty && (
              <Button asChild>
                <Link to={newDocumentPath}>
                  <Plus aria-hidden="true" />
                  New Document
                </Link>
              </Button>
            )}
          </div>
        )}
      </div>

      {isEmpty ? (
        <EmptyState title="No knowledge bases yet">
          {canManage
            ? 'Create one to start writing documents for this project.'
            : 'Documents appear here once a project owner publishes them.'}
        </EmptyState>
      ) : (
        <div className="grid min-w-0 grid-cols-1 items-start gap-4 lg:grid-cols-[16rem_minmax(0,1fr)]">
          <nav aria-label="Knowledge bases" className="min-w-0 rounded-lg border bg-white p-2">
            <ul className="flex flex-col gap-1">
              <li>
                <KnowledgeBaseLink to="?" label="All Documents" isCurrent={!selected} />
              </li>
              {knowledgeBases.data.map((knowledgeBase) => (
                <li key={knowledgeBase.id}>
                  <KnowledgeBaseLink
                    to={`?knowledgeBaseId=${knowledgeBase.id}`}
                    label={knowledgeBase.name}
                    count={knowledgeBase.documentCount}
                    isCurrent={knowledgeBase === selected}
                  />
                </li>
              ))}
            </ul>
          </nav>
          <div className="flex min-w-0 flex-col gap-4">
            {selected && (
              <KnowledgeBaseHeader
                knowledgeBase={selected}
                canManage={canManage}
                onEdit={() => setDialog({ kind: 'edit', knowledgeBase: selected })}
                onDelete={() => setDialog({ kind: 'delete', knowledgeBase: selected })}
              />
            )}
            <Documents
              key={selected?.id ?? 'all'}
              projectId={projectId}
              knowledgeBaseId={selected?.id}
              knowledgeBases={knowledgeBases.data}
              canManage={canManage}
            />
          </div>
        </div>
      )}

      {dialog?.kind === 'create' && (
        <KnowledgeBaseSettingsDialog
          projectId={projectId}
          onSaved={(saved) => setSearchParams({ knowledgeBaseId: saved.id })}
          onClose={() => setDialog(null)}
        />
      )}
      {dialog?.kind === 'edit' && (
        <KnowledgeBaseSettingsDialog
          projectId={projectId}
          knowledgeBase={dialog.knowledgeBase}
          onSaved={(saved) => setSearchParams({ knowledgeBaseId: saved.id })}
          onClose={() => setDialog(null)}
        />
      )}
      {dialog?.kind === 'delete' && (
        <DeleteKnowledgeBaseDialog
          projectId={projectId}
          knowledgeBase={dialog.knowledgeBase}
          onDeleted={() => setSearchParams({})}
          onClose={() => setDialog(null)}
        />
      )}
    </div>
  )
}

function KnowledgeBaseLink({ to, label, count, isCurrent }: { to: string; label: string; count?: number; isCurrent: boolean }) {
  return (
    <Link
      to={to}
      aria-current={isCurrent ? 'true' : undefined}
      className={cn(
        'flex min-h-10 min-w-0 items-center justify-between gap-2 rounded-md px-3 py-2 text-sm hover:bg-muted',
        isCurrent && 'bg-muted font-medium',
      )}
    >
      <span className="min-w-0 [overflow-wrap:anywhere]">{label}</span>
      {count !== undefined && (
        <span className="shrink-0 text-muted-foreground">
          {count}
          <span className="sr-only"> {count === 1 ? 'document' : 'documents'}</span>
        </span>
      )}
    </Link>
  )
}

function KnowledgeBaseHeader({
  knowledgeBase,
  canManage,
  onEdit,
  onDelete,
}: {
  knowledgeBase: KnowledgeBase
  canManage: boolean
  onEdit: () => void
  onDelete: () => void
}) {
  return (
    <header className="flex min-w-0 flex-col gap-3 rounded-lg border bg-white p-4 md:flex-row md:items-start md:justify-between">
      <div className="flex min-w-0 flex-col gap-1">
        <h3 className="text-lg font-semibold [overflow-wrap:anywhere]">{knowledgeBase.name}</h3>
        {knowledgeBase.description && (
          <p className="text-sm whitespace-pre-wrap text-muted-foreground [overflow-wrap:anywhere]">{knowledgeBase.description}</p>
        )}
        <div className="flex flex-wrap items-center gap-2 text-sm text-muted-foreground">
          {documentCountLabel(knowledgeBase.documentCount)}
          {!knowledgeBase.enabled && <AiRetrievalOffBadge />}
        </div>
      </div>
      {canManage && (
        <div role="group" aria-label="Knowledge base actions" className="flex shrink-0 flex-wrap gap-2">
          <Button variant="outline" onClick={onEdit}>
            <Pencil aria-hidden="true" />
            Edit
          </Button>
          <Button variant="outline" onClick={onDelete}>
            <Trash2 aria-hidden="true" />
            Delete
          </Button>
        </div>
      )}
    </header>
  )
}

function Documents({
  projectId,
  knowledgeBaseId,
  knowledgeBases,
  canManage,
}: {
  projectId: string
  knowledgeBaseId?: string
  knowledgeBases: KnowledgeBase[]
  canManage: boolean
}) {
  const session = useSession()
  const user = useCurrentUser()
  const [page, setPage] = useState(0)
  const documents = useQuery(
    listQueryOptions(session, documentList(user.id, projectId), {
      filters: { knowledgeBaseId },
      page,
      size: DEFAULT_PAGE_SIZE,
    }),
  )

  if (documents.status === 'pending') return <LoadingState label="Loading documents…" />
  if (documents.status === 'error') {
    const error = toRequestError(documents.error)
    if (error.kind === 'forbidden') return <AccessDenied />
    return <ErrorState error={error} onRetry={error.isRetryable ? () => void documents.refetch() : undefined} />
  }
  if (documents.data.totalElements === 0) {
    return (
      <EmptyState title="No documents yet">
        {canManage ? 'Choose New Document to write the first one.' : 'Nothing has been published here yet.'}
      </EmptyState>
    )
  }

  return (
    <section aria-label="Documents" className="flex min-w-0 flex-col gap-3">
      <ul className="flex min-w-0 flex-col divide-y rounded-lg border bg-white">
        {documents.data.content.map((document) => (
          <DocumentRow
            key={document.id}
            projectId={projectId}
            document={document}
            knowledgeBaseName={
              knowledgeBaseId ? undefined : knowledgeBases.find(({ id }) => id === document.knowledgeBaseId)?.name
            }
          />
        ))}
      </ul>
      {/* Also past the last page, which a deletion can leave the user on. */}
      {(documents.data.totalPages > 1 || page > 0) && (
        <PaginationControls page={page} totalPages={documents.data.totalPages} onPageChange={setPage} />
      )}
    </section>
  )
}

function DocumentRow({
  projectId,
  document,
  knowledgeBaseName,
}: {
  projectId: string
  document: DocumentSummary
  knowledgeBaseName?: string
}) {
  const details = [documentTypeLabel(document.type), knowledgeBaseName, `Updated ${formatDateTime(document.updatedAt)}`]
  return (
    <li className="flex min-w-0 flex-col gap-1 p-4">
      <div className="flex min-w-0 flex-wrap items-center gap-2">
        <Link
          to={`/projects/${projectId}/knowledge/documents/${document.id}`}
          className="min-w-0 font-medium [overflow-wrap:anywhere] hover:underline"
        >
          {document.title}
        </Link>
        <DocumentStatusBadges document={document} />
        {!document.enabled && <AiRetrievalOffBadge />}
      </div>
      <p className="text-sm text-muted-foreground [overflow-wrap:anywhere]">{details.filter(Boolean).join(' · ')}</p>
    </li>
  )
}
