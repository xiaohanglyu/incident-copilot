import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Info, LoaderCircle, Send } from 'lucide-react'
import { useState, type FormEvent } from 'react'
import { toRequestError, type RequestError } from '@/api/request-error'
import { FormField } from '@/components/form-field'
import { ErrorState, LoadingState } from '@/components/states'
import { Button } from '@/components/ui/button'
import { NativeSelect } from '@/components/ui/native-select'
import { Textarea } from '@/components/ui/textarea'
import { useRefreshGrants } from '@/features/access/use-access'
import { incidentKeys, type Incident } from '@/features/incidents/incident-api'
import { statusLabel, userLabel } from '@/features/incidents/incident-labels'
import { ServerError } from '@/features/incidents/new-incident-page'
import { chatKeys, fetchChatModels, modelLabels } from '@/features/project-chat/chat-api'
import { useCurrentUser, useSession } from '@/features/session/session-context'
import {
  fetchDefaultSession,
  investigationKeys,
  sendFirstMessage,
  sendMessage,
  type InvestigationMessage,
  type InvestigationSession,
} from './investigation-api'
import { useInvestigationMessages } from './use-investigation-messages'

const MODEL_ERRORS = new Set(['MODEL_NOT_FOUND', 'MODEL_UNAVAILABLE'])

/**
 * The investigation workspace: the incident's default conversation. Manual incident
 * controls never depend on it, so a failure here leaves the header usable.
 */
export function InvestigationChat({ incident }: { incident: Incident }) {
  return (
    <section aria-labelledby="workspace-heading" className="flex min-w-0 flex-col gap-3 rounded-lg border bg-white p-4">
      <h3 id="workspace-heading" className="font-semibold">
        Investigation
      </h3>
      {incident.actions.canViewInvestigationHistory ? (
        <Conversation incident={incident} />
      ) : (
        <p className="text-sm text-muted-foreground">{withoutAccessText(incident)}</p>
      )}
    </section>
  )
}

function withoutAccessText(incident: Incident) {
  if (incident.status === 'OPEN') return 'The investigation has not started.'
  if (incident.status === 'CANCELLED') return 'The incident was cancelled.'
  return 'Only the investigator and project owners can read this conversation.'
}

/** What to say when there is no conversation and none can be started. */
function noConversationText(incident: Incident) {
  if (incident.status === 'OPEN') return 'The investigation has not started.'
  if (incident.status === 'CANCELLED') return 'The incident was cancelled. No conversation was recorded for it.'
  return 'No conversation was recorded for this incident.'
}

/** The draft and the last failed Send, kept here so they survive the first Send creating the session. */
type Draft = {
  prompt: string
  setPrompt: (prompt: string) => void
  failure: RequestError | null
  setFailure: (failure: RequestError | null) => void
}

function Conversation({ incident }: { incident: Incident }) {
  const session = useSession()
  const user = useCurrentUser()
  const [prompt, setPrompt] = useState('')
  const [failure, setFailure] = useState<RequestError | null>(null)
  const draft: Draft = { prompt, setPrompt, failure, setFailure }
  const defaultSession = useQuery({
    queryKey: investigationKeys.session(user.id, incident.projectId, incident.id),
    queryFn: ({ signal }) => fetchDefaultSession(session, incident.projectId, incident.id, signal),
  })

  if (defaultSession.status === 'pending') return <LoadingState label="Loading the conversation…" />
  if (defaultSession.status === 'error') {
    const error = toRequestError(defaultSession.error)
    return (
      <ErrorState
        title="We couldn't load the conversation"
        error={error}
        onRetry={error.isRetryable ? () => void defaultSession.refetch() : undefined}
      />
    )
  }

  if (defaultSession.data === null) {
    if (incident.actions.canSendInvestigationMessage) return <FirstMessageForm incident={incident} draft={draft} />
    return <p className="text-sm text-muted-foreground">{noConversationText(incident)}</p>
  }
  return <SavedConversation incident={incident} investigationSession={defaultSession.data} draft={draft} />
}

/** Before the first Send: choose a model and write the first message. Nothing is saved until Send. */
function FirstMessageForm({ incident, draft }: { incident: Incident; draft: Draft }) {
  const session = useSession()
  const user = useCurrentUser()
  const queryClient = useQueryClient()
  const [modelId, setModelId] = useState('')
  const { prompt } = draft
  const models = useQuery({
    queryKey: chatKeys.models(user.id, incident.projectId),
    queryFn: ({ signal }) => fetchChatModels(session, incident.projectId, signal),
  })
  const send = useSendMessage(incident, draft, () =>
    sendFirstMessage(session, incident.projectId, incident.id, { modelId, prompt, incidentVersion: incident.version }),
  )
  const isOpen = incident.status === 'OPEN'

  if (models.status === 'pending') return <LoadingState label="Loading models…" />
  if (models.status === 'error') {
    const error = toRequestError(models.error)
    return (
      <ErrorState
        title="We couldn't load the models"
        error={error}
        onRetry={error.isRetryable ? () => void models.refetch() : undefined}
      />
    )
  }

  const labels = modelLabels(models.data)
  const canSend = modelId !== '' && prompt.trim() !== '' && !send.isPending

  function submit(event: FormEvent) {
    event.preventDefault()
    if (!canSend) return
    send.mutate(undefined, {
      onError: (error) => {
        if (MODEL_ERRORS.has(toRequestError(error).apiError?.code ?? '')) {
          void queryClient.invalidateQueries({ queryKey: chatKeys.models(user.id, incident.projectId) })
        }
      },
    })
  }

  return (
    <form className="flex min-w-0 flex-col gap-3" onSubmit={submit}>
      {isOpen && (
        <p className="flex items-start gap-2 text-sm text-muted-foreground">
          <Info aria-hidden="true" className="mt-0.5 size-4 shrink-0" />
          The investigation has not started. Sending the first message starts it, as does Start Investigation above.
        </p>
      )}
      {models.data.length === 0 ? (
        <p className="text-sm text-muted-foreground">
          No models are available. An admin can add or enable models in the model configuration.
        </p>
      ) : (
        <div className="max-w-md">
          <FormField label="Model">
            <NativeSelect value={modelId} disabled={send.isPending} onChange={(event) => setModelId(event.target.value)}>
              <option value="">Choose a model…</option>
              {models.data.map((model) => (
                <option key={model.id} value={model.id}>
                  {labels.get(model.id)}
                </option>
              ))}
              {modelId !== '' && !labels.has(modelId) && <option value={modelId}>No longer available ({modelId})</option>}
            </NativeSelect>
          </FormField>
        </div>
      )}
      <Composer
        prompt={prompt}
        onPromptChange={draft.setPrompt}
        isPending={send.isPending}
        canSend={canSend}
        submitLabel={isOpen ? 'Send and Start Investigation' : 'Send'}
        failure={draft.failure}
      />
    </form>
  )
}

function SavedConversation({
  incident,
  investigationSession,
  draft,
}: {
  incident: Incident
  investigationSession: InvestigationSession
  draft: Draft
}) {
  const session = useSession()
  const user = useCurrentUser()
  const { prompt } = draft
  const messages = useInvestigationMessages(incident.projectId, incident.id, investigationSession.id)
  const send = useSendMessage(incident, draft, () =>
    sendMessage(session, incident.projectId, incident.id, investigationSession.id, {
      prompt,
      version: investigationSession.version,
    }),
  )
  const hasPendingReply = messages.messages.some((message) => message.status === 'PENDING')
  const isActive = incident.status === 'INVESTIGATING'
  const canWrite = incident.actions.canSendInvestigationMessage && isActive && investigationSession.modelAvailable
  const canSend = canWrite && prompt.trim() !== '' && !send.isPending && !hasPendingReply

  function submit(event: FormEvent) {
    event.preventDefault()
    if (!canSend) return
    send.mutate(undefined)
  }

  const creator = investigationSession.createdBy.id === user.id ? 'You' : userLabel(investigationSession.createdBy)

  return (
    <div className="flex min-w-0 flex-col gap-3">
      <p className="text-sm text-muted-foreground">
        Model: <span className="font-mono [overflow-wrap:anywhere]">{investigationSession.modelId}</span>
      </p>
      {!investigationSession.modelAvailable && (
        <p role="status" className="flex items-start gap-2 rounded-md border border-amber-200 bg-amber-50 p-2 text-sm text-amber-950">
          <Info aria-hidden="true" className="mt-0.5 size-4 shrink-0" />
          This model is no longer available. The conversation stays readable, but no new message can be sent.
        </p>
      )}

      {messages.status === 'pending' && <LoadingState label="Loading messages…" />}
      {messages.status === 'error' && (
        <ErrorState
          title="We couldn't load the messages"
          error={toRequestError(messages.error)}
          onRetry={toRequestError(messages.error).isRetryable ? messages.refetch : undefined}
        />
      )}
      {messages.status === 'success' && (
        <div className="flex min-w-0 flex-col gap-2">
          {messages.hasOlder && (
            <Button
              type="button"
              variant="outline"
              size="sm"
              className="self-center"
              disabled={messages.isLoadingOlder}
              onClick={messages.loadOlder}
            >
              {messages.isLoadingOlder ? 'Loading…' : 'Load older messages'}
            </Button>
          )}
          <ol aria-label="Conversation" className="flex min-w-0 flex-col gap-2">
            {messages.messages.map((message) => (
              <MessageItem key={message.id} message={message} author={creator} />
            ))}
          </ol>
        </div>
      )}

      {canWrite ? (
        <form className="flex min-w-0 flex-col gap-3" onSubmit={submit}>
          <Composer
            prompt={prompt}
            onPromptChange={draft.setPrompt}
            isPending={send.isPending || hasPendingReply}
            canSend={canSend}
            submitLabel="Send"
            failure={draft.failure}
          />
        </form>
      ) : (
        incident.actions.canSendInvestigationMessage === false &&
        !isActive && (
          <p className="text-sm text-muted-foreground">
            The conversation is read-only while the incident is {statusLabel(incident.status)}.
          </p>
        )
      )}
    </div>
  )
}

function MessageItem({ message, author }: { message: InvestigationMessage; author: string }) {
  const isUser = message.role === 'USER'
  return (
    <li
      className={`flex min-w-0 flex-col gap-1 rounded-md border p-3 text-sm ${isUser ? 'bg-muted/40' : 'bg-white'}`}
      aria-label={isUser ? `Message from ${author}` : 'Reply'}
    >
      <span className="text-xs text-muted-foreground [overflow-wrap:anywhere]">
        {isUser ? author : `Reply from ${message.modelId ?? 'the model'}`}
      </span>
      {message.status === 'COMPLETE' && <p className="whitespace-pre-wrap [overflow-wrap:anywhere]">{message.content}</p>}
      {message.status === 'PENDING' && (
        <p className="flex items-center gap-2 text-muted-foreground">
          <LoaderCircle aria-hidden="true" className="size-4 animate-spin" />
          Waiting for the reply…
        </p>
      )}
      {message.status === 'FAILED' && (
        <p className="text-destructive">No reply: the model failed or did not answer in time. You can send again.</p>
      )}
      {message.status === 'INTERRUPTED' && (
        <p className="text-muted-foreground">No reply: the investigation ended before the model answered.</p>
      )}
    </li>
  )
}

function Composer({
  prompt,
  onPromptChange,
  isPending,
  canSend,
  submitLabel,
  failure,
}: {
  prompt: string
  onPromptChange: (prompt: string) => void
  isPending: boolean
  canSend: boolean
  submitLabel: string
  failure: RequestError | null
}) {
  return (
    <>
      <FormField label="Message">
        <Textarea rows={4} value={prompt} disabled={isPending} onChange={(event) => onPromptChange(event.target.value)} />
      </FormField>
      {failure && (
        <div role="alert" className="text-sm [overflow-wrap:anywhere] text-destructive">
          <ServerError message={failureMessage(failure)} requestId={failure.requestId} />
        </div>
      )}
      <div className="flex flex-wrap items-center justify-end gap-2">
        {isPending && (
          <span role="status" className="text-sm text-muted-foreground">
            Waiting for the reply…
          </span>
        )}
        <Button type="submit" disabled={!canSend}>
          <Send aria-hidden="true" />
          {submitLabel}
        </Button>
      </div>
    </>
  )
}

/** What to say about a failed Send. The draft is kept; nothing is ever sent again on its own. */
function failureMessage(failure: RequestError) {
  if (failure.kind === 'network') {
    return 'The reply did not arrive. The conversation was reloaded from what was saved: check it before sending again.'
  }
  if (failure.apiError?.code === 'MODEL_TIMEOUT') return 'The model did not answer in time. You can send again.'
  if (failure.apiError?.code === 'MODEL_PROVIDER_ERROR') return 'The model failed to answer. You can send again.'
  return failure.message
}

/**
 * A Send that is never retried. Whatever happens, the incident and its conversation are
 * reloaded before another Send is offered, so a conflict or a lost response shows what
 * was actually saved.
 */
function useSendMessage(incident: Incident, draft: Draft, send: () => Promise<InvestigationMessage>) {
  const queryClient = useQueryClient()
  const user = useCurrentUser()
  const refreshGrants = useRefreshGrants()

  const refresh = () =>
    Promise.all([
      queryClient.invalidateQueries({ queryKey: incidentKeys.incident(user.id, incident.projectId, incident.id) }),
      queryClient.invalidateQueries({ queryKey: incidentKeys.lists(user.id, incident.projectId) }),
    ])

  return useMutation({
    mutationFn: send,
    retry: false,
    onMutate: () => draft.setFailure(null),
    onSuccess: async () => {
      draft.setPrompt('')
      await refresh()
    },
    onError: async (error) => {
      const failure = toRequestError(error)
      draft.setFailure(failure)
      if (failure.kind === 'forbidden') void refreshGrants()
      await refresh()
    },
  })
}
