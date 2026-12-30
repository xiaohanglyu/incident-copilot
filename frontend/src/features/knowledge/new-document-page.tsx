import { useState } from 'react'
import { Link, Navigate, useParams, useSearchParams } from 'react-router'
import { toast } from 'sonner'
import { toRequestError } from '@/api/request-error'
import { FormField } from '@/components/form-field'
import { EmptyState, ErrorState, LoadingState } from '@/components/states'
import { Button } from '@/components/ui/button'
import { NativeSelect } from '@/components/ui/native-select'
import { AccessDenied, RequirePermission } from '@/features/access/access-denied'
import { ServerError } from '@/features/incidents/new-incident-page'
import { useSession } from '@/features/session/session-context'
import { logDebug } from '@/lib/logger'
import { DocumentDraftForm, emptyContent, isSameContent } from './document-draft-form'
import { createDocument, type KnowledgeBase } from './knowledge-api'
import { useKnowledgeBases, useKnowledgeChange } from './use-knowledge'

export function NewDocumentPage() {
  const projectId = useParams().projectId!
  return (
    <RequirePermission permission="MANAGE_DOCUMENTS" projectId={projectId}>
      <NewDocument projectId={projectId} />
    </RequirePermission>
  )
}

function NewDocument({ projectId }: { projectId: string }) {
  const knowledgeBases = useKnowledgeBases(projectId)

  if (knowledgeBases.status === 'pending') return <LoadingState label="Loading knowledge bases…" />
  if (knowledgeBases.status === 'error') {
    const error = toRequestError(knowledgeBases.error)
    if (error.kind === 'forbidden') return <AccessDenied />
    return <ErrorState error={error} onRetry={error.isRetryable ? () => void knowledgeBases.refetch() : undefined} />
  }
  if (knowledgeBases.data.length === 0) {
    return (
      <EmptyState title="Create a knowledge base first">
        Every document belongs to one.{' '}
        <Link className="underline" to={`/projects/${projectId}/knowledge`}>
          Back to Knowledge
        </Link>
      </EmptyState>
    )
  }
  return <NewDocumentForm projectId={projectId} knowledgeBases={knowledgeBases.data} />
}

/** Writes a first draft, then opens the document. Nothing is stored until it is saved. */
function NewDocumentForm({ projectId, knowledgeBases }: { projectId: string; knowledgeBases: KnowledgeBase[] }) {
  const session = useSession()
  const [searchParams] = useSearchParams()
  const [chosenId, setChosenId] = useState(searchParams.get('knowledgeBaseId'))
  const [content, setContent] = useState(emptyContent)
  // A base from an old link, or one deleted meanwhile, falls back to the first.
  const knowledgeBaseId = (knowledgeBases.find(({ id }) => id === chosenId) ?? knowledgeBases[0]!).id
  const create = useKnowledgeChange(
    projectId,
    () => createDocument(session, projectId, knowledgeBaseId, content),
    () => toast.success('Draft saved'),
  )
  const failure = create.error ? toRequestError(create.error) : null

  // The form is gone by the time this navigates, so its unsaved-changes guard is too.
  if (create.data) return <Navigate replace to={`/projects/${projectId}/knowledge/documents/${create.data.id}`} />

  return (
    <div className="flex min-w-0 flex-col gap-4">
      <h2 className="text-xl font-semibold">New Document</h2>
      <DocumentDraftForm
        content={content}
        onChange={setContent}
        hasUnsavedChanges={!isSameContent(content, emptyContent)}
        serverError={failure && <ServerError message={failure.message} requestId={failure.requestId} />}
        onSubmit={() => {
          logDebug('user.action', { action: 'create-document', projectId, knowledgeBaseId })
          create.mutate(undefined)
        }}
        actions={
          <div className="flex flex-wrap gap-2">
            <Button type="submit" disabled={create.isPending}>
              {create.isPending ? 'Saving…' : 'Save draft'}
            </Button>
            <Button asChild variant="outline">
              <Link to={`/projects/${projectId}/knowledge`}>Cancel</Link>
            </Button>
          </div>
        }
      >
        <FormField label="Knowledge base">
          <NativeSelect value={knowledgeBaseId} onChange={(event) => setChosenId(event.target.value)}>
            {knowledgeBases.map((knowledgeBase) => (
              <option key={knowledgeBase.id} value={knowledgeBase.id}>
                {knowledgeBase.name}
              </option>
            ))}
          </NativeSelect>
        </FormField>
      </DocumentDraftForm>
    </div>
  )
}
