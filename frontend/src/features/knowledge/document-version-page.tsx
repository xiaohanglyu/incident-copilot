import { useQuery, useQueryClient } from '@tanstack/react-query'
import { ArrowLeft, RotateCcw } from 'lucide-react'
import { useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router'
import { toast } from 'sonner'
import { toRequestError } from '@/api/request-error'
import { LoadingState } from '@/components/states'
import { StatusBadge } from '@/components/status-badge'
import { Button } from '@/components/ui/button'
import { Dialog, DialogClose, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from '@/components/ui/dialog'
import { RequirePermission } from '@/features/access/access-denied'
import { useAccess } from '@/features/access/use-access'
import { formatDateTime, userLabel } from '@/features/incidents/incident-labels'
import { ServerError } from '@/features/incidents/new-incident-page'
import { useCurrentUser, useSession } from '@/features/session/session-context'
import { logDebug } from '@/lib/logger'
import { DocumentContentView } from './document-content-view'
import { DocumentLoadFailure } from './document-load-failure'
import { fetchVersion, knowledgeKeys, rollBack, type DocumentVersion, type KnowledgeDocument } from './knowledge-api'
import { useDocument, useKnowledgeChange } from './use-knowledge'

export function DocumentVersionPage() {
  const { projectId, documentId, versionId } = useParams() as { projectId: string; documentId: string; versionId: string }
  return (
    <RequirePermission permission="VIEW_DOCUMENTS" projectId={projectId}>
      <VersionDetails key={versionId} projectId={projectId} documentId={documentId} versionId={versionId} />
    </RequirePermission>
  )
}

/** One publication exactly as it was, which managers can publish again. */
function VersionDetails({ projectId, documentId, versionId }: { projectId: string; documentId: string; versionId: string }) {
  const session = useSession()
  const user = useCurrentUser()
  const canManage = useAccess().can('MANAGE_DOCUMENTS', projectId)
  const document = useDocument(projectId, documentId)
  const version = useQuery({
    queryKey: knowledgeKeys.version(user.id, projectId, documentId, versionId),
    queryFn: ({ signal }) => fetchVersion(session, projectId, documentId, versionId, signal),
  })

  const failed = [document, version].find((query) => query.status === 'error')
  if (failed) {
    return (
      <DocumentLoadFailure
        projectId={projectId}
        error={toRequestError(failed.error)}
        onRetry={() => void failed.refetch()}
      />
    )
  }
  if (!document.data || !version.data) return <LoadingState label="Loading version…" />

  const isCurrent = document.data.currentVersionId === versionId
  return (
    <div className="flex min-w-0 flex-col gap-4">
      <Link
        to={`/projects/${projectId}/knowledge/documents/${documentId}`}
        className="flex w-fit items-center gap-1 text-sm text-muted-foreground hover:underline"
      >
        <ArrowLeft aria-hidden="true" className="size-4" />
        Current document
      </Link>
      <header className="flex min-w-0 flex-col items-start gap-3 rounded-lg border bg-white p-4">
        <h2 className="text-xl font-semibold [overflow-wrap:anywhere]">{version.data.title}</h2>
        <StatusBadge tone={isCurrent ? 'success' : 'neutral'}>
          {isCurrent ? 'Current version' : 'Earlier version'} v{version.data.versionNumber}
        </StatusBadge>
        {canManage && !isCurrent && <RollBack projectId={projectId} document={document.data} version={version.data} />}
      </header>
      <DocumentContentView
        content={version.data}
        caption={`Published by ${userLabel(version.data.publishedBy)} on ${formatDateTime(version.data.publishedAt)}`}
      />
    </div>
  )
}

function RollBack({
  projectId,
  document,
  version,
}: {
  projectId: string
  document: KnowledgeDocument
  version: DocumentVersion
}) {
  const session = useSession()
  const user = useCurrentUser()
  const queryClient = useQueryClient()
  const navigate = useNavigate()
  const [isConfirming, setIsConfirming] = useState(false)
  const documentKey = knowledgeKeys.document(user.id, projectId, document.id)
  const change = useKnowledgeChange(
    projectId,
    () => rollBack(session, projectId, document, version.id),
    (published) => {
      void queryClient.invalidateQueries({ queryKey: knowledgeKeys.all(user.id, projectId) })
      toast.success(`Version ${published.versionNumber} published`)
      void navigate(`/projects/${projectId}/knowledge/documents/${document.id}`)
    },
  )
  const failure = change.error ? toRequestError(change.error) : null

  function close() {
    setIsConfirming(false)
    // The refusal may mean the document changed: read it again before another attempt.
    if (failure) void queryClient.invalidateQueries({ queryKey: documentKey })
    change.reset()
  }

  if (document.hasDraft) {
    return (
      <p className="text-sm text-muted-foreground">
        This document has unpublished changes. Publish them before you roll back.
      </p>
    )
  }
  return (
    <>
      <Button variant="outline" onClick={() => setIsConfirming(true)}>
        <RotateCcw aria-hidden="true" />
        Roll back to this version
      </Button>
      <Dialog open={isConfirming} onOpenChange={(open) => !open && close()}>
        <DialogContent>
          <DialogHeader>
            <DialogTitle>Roll back to v{version.versionNumber}?</DialogTitle>
            <DialogDescription>
              Its content is published again as a new version. The versions in between stay in the history.
            </DialogDescription>
          </DialogHeader>
          {failure && (
            <div role="alert" className="text-sm [overflow-wrap:anywhere] text-destructive">
              <ServerError message={failure.message} requestId={failure.requestId} />
            </div>
          )}
          <DialogFooter>
            <DialogClose asChild>
              <Button variant="outline">Cancel</Button>
            </DialogClose>
            <Button
              disabled={change.isPending || failure !== null}
              onClick={() => {
                logDebug('user.action', {
                  action: 'roll-back-document',
                  projectId,
                  documentId: document.id,
                  versionId: version.id,
                })
                change.mutate()
              }}
            >
              Roll back
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>
    </>
  )
}
