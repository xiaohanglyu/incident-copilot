import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { ArrowLeft, Trash2 } from 'lucide-react'
import { useState } from 'react'
import { Link, Navigate, useParams } from 'react-router'
import { toast } from 'sonner'
import { toRequestError, type RequestError } from '@/api/request-error'
import { FormField } from '@/components/form-field'
import { EmptyState, ErrorState, LoadingState } from '@/components/states'
import { StatusBadge } from '@/components/status-badge'
import { Button } from '@/components/ui/button'
import { Checkbox } from '@/components/ui/checkbox'
import { Dialog, DialogClose, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from '@/components/ui/dialog'
import { Label } from '@/components/ui/label'
import { NativeSelect } from '@/components/ui/native-select'
import { AccessDenied, RequirePermission } from '@/features/access/access-denied'
import { formatDateTime, userLabel } from '@/features/incidents/incident-labels'
import { ServerError } from '@/features/incidents/new-incident-page'
import { useCurrentUser, useSession } from '@/features/session/session-context'
import { logDebug } from '@/lib/logger'
import { contentOf, DocumentDraftForm, isSameContent } from './document-draft-form'
import {
  deleteDocument,
  fetchDocument,
  fetchDraft,
  knowledgeKeys,
  saveDraft,
  updateDocument,
  type DocumentContent,
  type DocumentDraft,
  type KnowledgeDocument,
} from './knowledge-api'
import { useKnowledgeBases, useKnowledgeChange } from './use-knowledge'

export function DocumentPage() {
  const { projectId, documentId } = useParams() as { projectId: string; documentId: string }
  return (
    <RequirePermission permission="MANAGE_DOCUMENTS" projectId={projectId}>
      <DocumentWorkspace key={documentId} projectId={projectId} documentId={documentId} />
    </RequirePermission>
  )
}

/** A document's settings and its draft. They are read and saved apart, each with its own revision. */
function DocumentWorkspace({ projectId, documentId }: { projectId: string; documentId: string }) {
  const session = useSession()
  const user = useCurrentUser()
  const [isDeleted, setIsDeleted] = useState(false)
  const document = useQuery({
    queryKey: knowledgeKeys.document(user.id, projectId, documentId),
    queryFn: ({ signal }) => fetchDocument(session, projectId, documentId, signal),
    enabled: !isDeleted,
  })
  const draft = useQuery({
    queryKey: knowledgeKeys.draft(user.id, projectId, documentId),
    queryFn: ({ signal }) => fetchDraft(session, projectId, documentId, signal),
    enabled: !isDeleted,
  })

  if (isDeleted) return <Navigate replace to={`/projects/${projectId}/knowledge`} />
  // Once both are shown, a failed refresh keeps the editor, and what was typed in it, on screen.
  if (!document.data || !draft.data) {
    const failed = [document, draft].find((query) => query.status === 'error')
    if (!failed) return <LoadingState label="Loading document…" />
    return <LoadFailure projectId={projectId} error={toRequestError(failed.error)} onRetry={() => void failed.refetch()} />
  }

  return (
    <div className="flex min-w-0 flex-col gap-4">
      <Link
        to={`/projects/${projectId}/knowledge?knowledgeBaseId=${document.data.knowledgeBaseId}`}
        className="flex w-fit items-center gap-1 text-sm text-muted-foreground hover:underline"
      >
        <ArrowLeft aria-hidden="true" className="size-4" />
        Knowledge
      </Link>
      <DocumentSettings projectId={projectId} document={document.data} onDeleted={() => setIsDeleted(true)} />
      <DraftEditor projectId={projectId} draft={draft.data} />
    </div>
  )
}

function LoadFailure({ projectId, error, onRetry }: { projectId: string; error: RequestError; onRetry: () => void }) {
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

/** Title, AI Retrieval, the base the document is in, and deletion. */
function DocumentSettings({
  projectId,
  document,
  onDeleted,
}: {
  projectId: string
  document: KnowledgeDocument
  onDeleted: () => void
}) {
  const session = useSession()
  const user = useCurrentUser()
  const queryClient = useQueryClient()
  const knowledgeBases = useKnowledgeBases(projectId)
  const [chosenBaseId, setChosenBaseId] = useState<string | null>(null)
  const [isDeleting, setIsDeleting] = useState(false)
  const documentKey = knowledgeKeys.document(user.id, projectId, document.id)
  const change = useKnowledgeChange(
    projectId,
    (next: { knowledgeBaseId: string } | { enabled: boolean }) => updateDocument(session, projectId, document, next),
    (updated, next) => {
      queryClient.setQueryData(documentKey, updated)
      if ('knowledgeBaseId' in next) {
        setChosenBaseId(null)
        toast.success('Document moved')
      } else {
        toast.success(updated.enabled ? 'AI Retrieval is on' : 'AI Retrieval is off')
      }
    },
  )
  const failure = change.error ? toRequestError(change.error) : null
  const failureCode = failure?.apiError?.code
  const currentBase = knowledgeBases.data?.find(({ id }) => id === document.knowledgeBaseId)
  const targetBaseId = chosenBaseId ?? document.knowledgeBaseId

  return (
    <section aria-label="Document settings" className="flex min-w-0 flex-col gap-4 rounded-lg border bg-white p-4">
      <div className="flex min-w-0 flex-col gap-3 md:flex-row md:items-start md:justify-between">
        <div className="flex min-w-0 flex-col gap-2">
          <h2 className="text-xl font-semibold [overflow-wrap:anywhere]">{document.title}</h2>
          <StatusBadge tone="neutral">Draft</StatusBadge>
        </div>
        <Button variant="outline" className="shrink-0 self-start" onClick={() => setIsDeleting(true)}>
          <Trash2 aria-hidden="true" />
          Delete
        </Button>
      </div>
      <div className="flex min-w-0 flex-col gap-3 sm:flex-row sm:items-end">
        <div className="min-w-0 sm:w-72">
          <FormField label="Knowledge base">
            <NativeSelect
              value={targetBaseId}
              disabled={!knowledgeBases.data}
              onChange={(event) => setChosenBaseId(event.target.value)}
            >
              {!currentBase && <option value={document.knowledgeBaseId}>Current knowledge base</option>}
              {knowledgeBases.data?.map((knowledgeBase) => (
                <option key={knowledgeBase.id} value={knowledgeBase.id}>
                  {knowledgeBase.name}
                </option>
              ))}
            </NativeSelect>
          </FormField>
        </div>
        <Button
          variant="outline"
          disabled={targetBaseId === document.knowledgeBaseId || change.isPending}
          onClick={() => {
            logDebug('user.action', { action: 'move-document', projectId, documentId: document.id })
            change.mutate({ knowledgeBaseId: targetBaseId })
          }}
        >
          Move
        </Button>
      </div>
      <div className="flex flex-col gap-1">
        <Label className="flex items-center gap-2">
          <Checkbox
            checked={document.enabled}
            disabled={change.isPending}
            onChange={(event) => {
              logDebug('user.action', { action: 'change-ai-retrieval', projectId, documentId: document.id })
              change.mutate({ enabled: event.target.checked })
            }}
          />
          AI Retrieval
        </Label>
        {currentBase && !currentBase.enabled && (
          <p className="text-sm text-muted-foreground">
            AI Retrieval is off for {currentBase.name}, so AI searches skip this document whatever its own setting.
          </p>
        )}
      </div>
      {failure && (
        <div role="alert" className="flex flex-col items-start gap-2 text-sm [overflow-wrap:anywhere] text-destructive">
          <ServerError message={failure.message} requestId={failure.requestId} />
          {failureCode === 'DOCUMENT_TITLE_ALREADY_EXISTS' && <p>Change this document's title and save it, then move it.</p>}
          {failureCode === 'DOCUMENT_REVISION_CONFLICT' && (
            <Button
              variant="outline"
              size="sm"
              onClick={async () => {
                await queryClient.invalidateQueries({ queryKey: documentKey })
                setChosenBaseId(null)
                change.reset()
              }}
            >
              Reload settings
            </Button>
          )}
        </div>
      )}
      {isDeleting && (
        <DeleteDocumentDialog
          projectId={projectId}
          document={document}
          onDeleted={onDeleted}
          onClose={() => setIsDeleting(false)}
        />
      )}
    </section>
  )
}

function DeleteDocumentDialog({
  projectId,
  document,
  onDeleted,
  onClose,
}: {
  projectId: string
  document: KnowledgeDocument
  onDeleted: () => void
  onClose: () => void
}) {
  const session = useSession()
  const remove = useKnowledgeChange(
    projectId,
    () => deleteDocument(session, projectId, document.id),
    () => {
      toast.success(`${document.title} was deleted`)
      onDeleted()
    },
  )
  const failure = remove.error ? toRequestError(remove.error) : null
  return (
    <Dialog open onOpenChange={(open) => !open && onClose()}>
      <DialogContent>
        <DialogHeader>
          <DialogTitle>Delete this document?</DialogTitle>
          <DialogDescription className="[overflow-wrap:anywhere]">
            {document.title} and its draft will be deleted. You cannot undo this.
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
            variant="destructive"
            disabled={remove.isPending}
            onClick={() => {
              logDebug('user.action', { action: 'delete-document', projectId, documentId: document.id })
              remove.mutate(undefined)
            }}
          >
            Delete
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  )
}

/**
 * Edits the draft from the revision it was read at. A newer draft from the server replaces
 * the text only while nothing is unsaved; otherwise the save conflicts and the user chooses.
 */
function DraftEditor({ projectId, draft }: { projectId: string; draft: DocumentDraft }) {
  const session = useSession()
  const user = useCurrentUser()
  const queryClient = useQueryClient()
  const [saved, setSaved] = useState(draft)
  const [content, setContent] = useState(() => contentOf(draft))
  const draftKey = knowledgeKeys.draft(user.id, projectId, draft.documentId)
  const hasUnsavedChanges = !isSameContent(content, contentOf(saved))

  function replaceWith(latest: DocumentDraft) {
    setSaved(latest)
    setContent(contentOf(latest))
  }

  if (draft.revision > saved.revision && !hasUnsavedChanges) replaceWith(draft)

  const save = useKnowledgeChange(
    projectId,
    (submitted: DocumentContent) => saveDraft(session, projectId, draft.documentId, submitted, saved.revision),
    (next, submitted) => {
      setSaved(next)
      // Keep anything typed while the save was on its way.
      setContent((current) => (current === submitted ? contentOf(next) : current))
      queryClient.setQueryData(draftKey, next)
      void queryClient.invalidateQueries({ queryKey: knowledgeKeys.document(user.id, projectId, draft.documentId) })
      toast.success('Draft saved')
    },
  )
  const reload = useMutation({
    mutationFn: () => fetchDraft(session, projectId, draft.documentId),
    onSuccess: (latest) => {
      queryClient.setQueryData(draftKey, latest)
      replaceWith(latest)
      save.reset()
    },
  })
  const cause = reload.error ?? save.error
  const failure = cause ? toRequestError(cause) : null
  const isConflict = toRequestError(save.error).apiError?.code === 'DOCUMENT_DRAFT_REVISION_CONFLICT'

  return (
    <DocumentDraftForm
      content={content}
      onChange={setContent}
      hasUnsavedChanges={hasUnsavedChanges}
      serverError={
        failure && (
          <>
            <ServerError message={failure.message} requestId={failure.requestId} />
            {isConflict && (
              <>
                <p>Your edits are still here. Copy what you need before you reload.</p>
                <Button type="button" variant="outline" size="sm" disabled={reload.isPending} onClick={() => reload.mutate()}>
                  Discard my edits and reload
                </Button>
              </>
            )}
          </>
        )
      }
      onSubmit={() => {
        logDebug('user.action', { action: 'save-draft', projectId, documentId: draft.documentId })
        save.mutate(content)
      }}
      actions={
        <div className="flex flex-wrap items-center gap-3">
          <Button type="submit" disabled={!hasUnsavedChanges || save.isPending || reload.isPending}>
            {save.isPending ? 'Saving…' : 'Save draft'}
          </Button>
          <p role="status" className="text-sm text-muted-foreground">
            {hasUnsavedChanges
              ? 'Unsaved changes'
              : `Saved by ${userLabel(saved.updatedBy)} on ${formatDateTime(saved.updatedAt)}`}
          </p>
        </div>
      }
    />
  )
}
