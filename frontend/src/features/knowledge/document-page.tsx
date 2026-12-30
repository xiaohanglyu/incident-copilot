import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { ArrowLeft, Pencil, Trash2 } from 'lucide-react'
import { useState } from 'react'
import { Link, Navigate, useNavigate, useParams } from 'react-router'
import { toast } from 'sonner'
import { toRequestError } from '@/api/request-error'
import { FormField } from '@/components/form-field'
import { LoadingState } from '@/components/states'
import { Button } from '@/components/ui/button'
import { Checkbox } from '@/components/ui/checkbox'
import { Dialog, DialogClose, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from '@/components/ui/dialog'
import { Label } from '@/components/ui/label'
import { NativeSelect } from '@/components/ui/native-select'
import { RequirePermission } from '@/features/access/access-denied'
import { useAccess } from '@/features/access/use-access'
import { formatDateTime, userLabel } from '@/features/incidents/incident-labels'
import { ServerError } from '@/features/incidents/new-incident-page'
import { useCurrentUser, useSession } from '@/features/session/session-context'
import { logDebug } from '@/lib/logger'
import { DocumentContentView } from './document-content-view'
import { contentOf, DocumentDraftForm, isSameContent } from './document-draft-form'
import { DocumentLoadFailure } from './document-load-failure'
import { DocumentVersionList } from './document-version-list'
import {
  deleteDocument,
  fetchDraft,
  knowledgeKeys,
  publishDraft,
  saveDraft,
  updateDocument,
  type DocumentContent,
  type DocumentDraft,
  type KnowledgeDocument,
} from './knowledge-api'
import { DocumentStatusBadges } from './knowledge-labels'
import { useDocument, useKnowledgeBases, useKnowledgeChange } from './use-knowledge'

/** The published document. One that was never published opens in its editor instead. */
export function DocumentPage() {
  const { projectId, documentId } = useParams() as { projectId: string; documentId: string }
  return (
    <RequirePermission permission="VIEW_DOCUMENTS" projectId={projectId}>
      <DocumentWorkspace key={documentId} projectId={projectId} documentId={documentId} isEditing={false} />
    </RequirePermission>
  )
}

/** The document's draft, which readers do not see until it is published. */
export function DocumentEditPage() {
  const { projectId, documentId } = useParams() as { projectId: string; documentId: string }
  return (
    <RequirePermission permission="MANAGE_DOCUMENTS" projectId={projectId}>
      <DocumentWorkspace key={documentId} projectId={projectId} documentId={documentId} isEditing />
    </RequirePermission>
  )
}

/** A document's settings, for its managers, above its published content or its draft. */
function DocumentWorkspace({
  projectId,
  documentId,
  isEditing,
}: {
  projectId: string
  documentId: string
  isEditing: boolean
}) {
  const [isDeleted, setIsDeleted] = useState(false)
  const canManage = useAccess().can('MANAGE_DOCUMENTS', projectId)
  const document = useDocument(projectId, documentId, !isDeleted)
  const documentPath = `/projects/${projectId}/knowledge/documents/${documentId}`

  if (isDeleted) return <Navigate replace to={`/projects/${projectId}/knowledge`} />
  // Once the document is shown, a failed refresh keeps the page, and what was typed in it, on screen.
  if (!document.data) {
    if (document.status !== 'error') return <LoadingState label="Loading document…" />
    return (
      <DocumentLoadFailure
        projectId={projectId}
        error={toRequestError(document.error)}
        onRetry={() => void document.refetch()}
      />
    )
  }
  if (!isEditing && canManage && document.data.status === 'DRAFT') return <Navigate replace to={`${documentPath}/edit`} />

  return (
    <div className="flex min-w-0 flex-col gap-4">
      <Link
        to={`/projects/${projectId}/knowledge?knowledgeBaseId=${document.data.knowledgeBaseId}`}
        className="flex w-fit items-center gap-1 text-sm text-muted-foreground hover:underline"
      >
        <ArrowLeft aria-hidden="true" className="size-4" />
        Knowledge
      </Link>
      {canManage ? (
        <DocumentSettings projectId={projectId} document={document.data} onDeleted={() => setIsDeleted(true)} />
      ) : (
        <header className="flex min-w-0 flex-col gap-2 rounded-lg border bg-white p-4">
          <h2 className="text-xl font-semibold [overflow-wrap:anywhere]">{document.data.title}</h2>
          <div className="flex flex-wrap gap-2">
            <DocumentStatusBadges document={document.data} />
          </div>
        </header>
      )}
      {isEditing ? (
        <DraftSection projectId={projectId} document={document.data} />
      ) : (
        <>
          {canManage && (
            <Button asChild className="self-start">
              <Link to={`${documentPath}/edit`}>
                <Pencil aria-hidden="true" />
                {document.data.hasDraft ? 'Continue editing' : 'Edit'}
              </Link>
            </Button>
          )}
          <DocumentContentView
            content={document.data}
            caption={`Published by ${userLabel(document.data.updatedBy)} on ${formatDateTime(document.data.updatedAt)}`}
          />
          <DocumentVersionList projectId={projectId} document={document.data} />
        </>
      )}
    </div>
  )
}

/** Loads the draft, or what a new one starts from. */
function DraftSection({ projectId, document }: { projectId: string; document: KnowledgeDocument }) {
  const session = useSession()
  const user = useCurrentUser()
  const draft = useQuery({
    queryKey: knowledgeKeys.draft(user.id, projectId, document.id),
    queryFn: ({ signal }) => fetchDraft(session, projectId, document.id, signal),
  })

  if (draft.data) return <DraftEditor projectId={projectId} document={document} draft={draft.data} />
  if (draft.status !== 'error') return <LoadingState label="Loading draft…" />
  return (
    <DocumentLoadFailure
      projectId={projectId}
      error={toRequestError(draft.error)}
      onRetry={() => void draft.refetch()}
    />
  )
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
          <div className="flex flex-wrap gap-2">
            <DocumentStatusBadges document={document} />
          </div>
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
            {document.title}, its draft and its version history will no longer be available. You cannot undo this.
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
              remove.mutate()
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
 * Only saved text can be published.
 */
function DraftEditor({
  projectId,
  document,
  draft,
}: {
  projectId: string
  document: KnowledgeDocument
  draft: DocumentDraft
}) {
  const session = useSession()
  const user = useCurrentUser()
  const queryClient = useQueryClient()
  const navigate = useNavigate()
  const [saved, setSaved] = useState(draft)
  const [content, setContent] = useState(() => contentOf(draft))
  const draftKey = knowledgeKeys.draft(user.id, projectId, draft.documentId)
  const documentKey = knowledgeKeys.document(user.id, projectId, draft.documentId)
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
      queryClient.setQueryData<KnowledgeDocument>(documentKey, (current) => current && { ...current, hasDraft: true })
      void queryClient.invalidateQueries({ queryKey: documentKey })
      toast.success('Draft saved')
    },
  )
  const publish = useKnowledgeChange(
    projectId,
    () => publishDraft(session, projectId, draft.documentId, saved.revision),
    (version) => {
      // Shown at once, so the document's page never takes it for an unpublished one.
      queryClient.setQueryData<KnowledgeDocument>(
        documentKey,
        (current) =>
          current && {
            ...current,
            status: 'PUBLISHED',
            currentVersionId: version.id,
            versionNumber: version.versionNumber,
            hasDraft: false,
            title: version.title,
            description: version.description,
            type: version.type,
            tags: version.tags,
            body: version.body,
            updatedBy: version.publishedBy,
            updatedAt: version.publishedAt,
          },
      )
      void queryClient.invalidateQueries({ queryKey: knowledgeKeys.all(user.id, projectId) })
      toast.success(`Version ${version.versionNumber} published`)
      void navigate(`/projects/${projectId}/knowledge/documents/${draft.documentId}`)
    },
  )
  const reload = useMutation({
    mutationFn: () => fetchDraft(session, projectId, draft.documentId),
    onSuccess: (latest) => {
      queryClient.setQueryData(draftKey, latest)
      void queryClient.invalidateQueries({ queryKey: documentKey })
      replaceWith(latest)
      save.reset()
      publish.reset()
    },
  })
  const isBusy = save.isPending || publish.isPending || reload.isPending
  const cause = reload.error ?? publish.error ?? save.error
  const failure = cause ? toRequestError(cause) : null
  const isConflict = [publish.error, save.error].some(
    (error) => toRequestError(error).apiError?.code === 'DOCUMENT_DRAFT_REVISION_CONFLICT',
  )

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
                {hasUnsavedChanges && <p>Your edits are still here. Copy what you need before you reload.</p>}
                <Button type="button" variant="outline" size="sm" disabled={reload.isPending} onClick={() => reload.mutate()}>
                  {hasUnsavedChanges ? 'Discard my edits and reload' : 'Reload draft'}
                </Button>
              </>
            )}
          </>
        )
      }
      onSubmit={() => {
        logDebug('user.action', { action: 'save-draft', projectId, documentId: draft.documentId })
        publish.reset()
        save.mutate(content)
      }}
      actions={
        <div className="flex flex-wrap items-center gap-3">
          <Button type="submit" disabled={!hasUnsavedChanges || isBusy}>
            {save.isPending ? 'Saving…' : 'Save draft'}
          </Button>
          <Button
            type="button"
            variant="outline"
            disabled={hasUnsavedChanges || !document.hasDraft || isBusy}
            onClick={() => {
              logDebug('user.action', { action: 'publish-document', projectId, documentId: draft.documentId })
              save.reset()
              publish.mutate()
            }}
          >
            {publish.isPending ? 'Publishing…' : 'Publish'}
          </Button>
          <p role="status" className="text-sm text-muted-foreground">
            {draftStatus(document, saved, hasUnsavedChanges)}
          </p>
        </div>
      }
    />
  )
}

function draftStatus(document: KnowledgeDocument, saved: DocumentDraft, hasUnsavedChanges: boolean) {
  if (hasUnsavedChanges) return 'Unsaved changes'
  if (!document.hasDraft) return 'No changes since the published version'
  return `Saved by ${userLabel(saved.updatedBy)} on ${formatDateTime(saved.updatedAt)}`
}
