import { useQuery, useQueryClient } from '@tanstack/react-query'
import { Info, LoaderCircle, Send, Square } from 'lucide-react'
import { useEffect, useId, useState, type FormEvent } from 'react'
import { useParams } from 'react-router'
import { toRequestError } from '@/api/request-error'
import { FormField } from '@/components/form-field'
import { EmptyState, ErrorState, LoadingState } from '@/components/states'
import { StatusBadge } from '@/components/status-badge'
import { Button } from '@/components/ui/button'
import { Checkbox } from '@/components/ui/checkbox'
import { Label } from '@/components/ui/label'
import { NativeSelect } from '@/components/ui/native-select'
import { Textarea } from '@/components/ui/textarea'
import { AccessDenied } from '@/features/access/access-denied'
import type { Project } from '@/features/projects/project-api'
import { useProject } from '@/features/projects/use-projects'
import { useCurrentUser, useSession } from '@/features/session/session-context'
import { chatKeys, fetchChatModels, modelLabels } from './chat-api'
import { useChatReply, type ChatReply } from './use-chat-reply'

const MODEL_ERRORS = new Set(['MODEL_NOT_FOUND', 'MODEL_UNAVAILABLE'])

export function ProjectChatPage() {
  const projectId = useParams().projectId!
  const project = useProject(projectId)

  if (project.status === 'pending') return <LoadingState label="Loading project…" />
  if (project.status === 'error') {
    const error = toRequestError(project.error)
    if (error.kind === 'forbidden') return <AccessDenied />
    if (error.status === 404) return <ErrorState title="Project not found" error={error} />
    return <ErrorState error={error} onRetry={error.isRetryable ? () => void project.refetch() : undefined} />
  }
  if (project.data.status !== 'ACTIVE') {
    return (
      <EmptyState title="Project Chat is off for this project">
        {project.data.name} is disabled. Chat works again once an admin reactivates it.
      </EmptyState>
    )
  }

  return <ProjectChat project={project.data} />
}

/**
 * One prompt, one model, one reply. Nothing here is kept: leaving the page, switching
 * projects or signing out stops the reply and forgets the prompt, the model and the reply.
 */
function ProjectChat({ project }: { project: Project }) {
  const session = useSession()
  const me = useCurrentUser()
  const queryClient = useQueryClient()
  const streamingId = useId()
  const [modelId, setModelId] = useState('')
  const [prompt, setPrompt] = useState('')
  const [isStreaming, setStreaming] = useState(true)
  const { reply, send, stop } = useChatReply(project.id)
  const models = useQuery({
    queryKey: chatKeys.models(me.id, project.id),
    queryFn: ({ signal }) => fetchChatModels(session, project.id, signal),
  })

  const isPending = reply?.status === 'pending'
  const labels = modelLabels(models.data ?? [])
  const isListed = labels.has(modelId)
  const canSend = modelId !== '' && prompt.trim() !== '' && !isPending

  async function submit(event: FormEvent) {
    event.preventDefault()
    if (!canSend) return
    await send({ modelId, prompt }, isStreaming)
  }

  // A model that went away since the list loaded: show the list as it is now. The
  // selection stays as it was, so nothing else is ever sent in its place.
  const failure = reply?.status === 'failed' ? reply.error : null
  useEffect(() => {
    if (failure?.apiError && MODEL_ERRORS.has(failure.apiError.code)) {
      void queryClient.invalidateQueries({ queryKey: chatKeys.models(me.id, project.id) })
    }
  }, [failure, queryClient, me.id, project.id])

  return (
    <section className="flex max-w-3xl min-w-0 flex-col gap-4">
      <div className="min-w-0">
        <h2 className="text-2xl font-semibold [overflow-wrap:anywhere]">{project.name}</h2>
        <p className="text-muted-foreground">Project Chat</p>
      </div>

      <div className="flex items-start gap-2 rounded-lg border border-sky-200 bg-sky-50 p-3 text-sm text-sky-950">
        <Info aria-hidden="true" className="mt-0.5 size-4 shrink-0" />
        <p>
          Each prompt goes to the model you choose, on its own. The model does not see this project's data, its incidents,
          or your earlier messages. To ask about an update, paste it into your prompt.
        </p>
      </div>

      {models.status === 'pending' && <LoadingState label="Loading models…" />}
      {models.status === 'error' && (
        <ErrorState
          title="We couldn't load the models"
          error={toRequestError(models.error)}
          onRetry={toRequestError(models.error).isRetryable ? () => void models.refetch() : undefined}
        />
      )}
      {models.status === 'success' && models.data.length === 0 && (
        <EmptyState title="No models are available">An admin can add or enable models in the model configuration.</EmptyState>
      )}

      {models.status === 'success' && models.data.length > 0 && (
        <form className="flex flex-col gap-4" onSubmit={(event) => void submit(event)}>
          <div className="max-w-md">
            <FormField label="Model">
              <NativeSelect value={modelId} onChange={(event) => setModelId(event.target.value)}>
                <option value="">Choose a model…</option>
                {models.data.map((model) => (
                  <option key={model.id} value={model.id}>
                    {labels.get(model.id)}
                  </option>
                ))}
                {modelId !== '' && !isListed && <option value={modelId}>No longer available ({modelId})</option>}
              </NativeSelect>
            </FormField>
          </div>
          <FormField label="Prompt">
            <Textarea
              rows={6}
              value={prompt}
              onChange={(event) => setPrompt(event.target.value)}
              placeholder="Explain this update in plain language: …"
            />
          </FormField>
          <div className="flex flex-wrap items-center justify-between gap-3">
            <div className="flex items-center gap-2">
              <Checkbox id={streamingId} checked={isStreaming} onChange={(event) => setStreaming(event.target.checked)} />
              <Label htmlFor={streamingId}>Show the reply as it is written</Label>
            </div>
            <div className="flex gap-2">
              {isPending && (
                <Button type="button" variant="outline" onClick={stop}>
                  <Square aria-hidden="true" />
                  Stop
                </Button>
              )}
              <Button type="submit" disabled={!canSend}>
                <Send aria-hidden="true" />
                Send
              </Button>
            </div>
          </div>
        </form>
      )}

      {reply && <ReplyView reply={reply} />}
    </section>
  )
}

/** The model's text as plain text, never as HTML, with what happened to it. */
function ReplyView({ reply }: { reply: ChatReply }) {
  const isIncomplete = reply.status === 'stopped' || (reply.status === 'failed' && reply.text !== '')
  return (
    <section aria-label="Reply" aria-busy={reply.status === 'pending'} className="flex flex-col gap-3 rounded-lg border bg-white p-4">
      <div role="status" className="flex flex-wrap items-center gap-2 text-sm text-muted-foreground">
        {reply.status === 'pending' && (
          <>
            <LoaderCircle aria-hidden="true" className="size-4 animate-spin" />
            Generating…
          </>
        )}
        {reply.status === 'complete' && 'Reply'}
        {reply.status === 'stopped' && 'Stopped.'}
        {isIncomplete && <StatusBadge tone="warning">Incomplete</StatusBadge>}
      </div>
      {reply.text !== '' && <div className="whitespace-pre-wrap [overflow-wrap:anywhere]">{reply.text}</div>}
      {reply.status === 'complete' && reply.text === '' && <p className="text-sm text-muted-foreground">The model sent an empty reply.</p>}
      {reply.status === 'failed' && (
        <ErrorState
          title={reply.error.apiError?.code === 'MODEL_TIMEOUT' ? 'The model took too long' : 'The reply failed'}
          error={reply.error}
        />
      )}
    </section>
  )
}
