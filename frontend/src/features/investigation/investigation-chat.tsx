import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Info, LoaderCircle, Send, Square } from 'lucide-react'
import { useEffect, useId, useRef, useState, type FormEvent } from 'react'
import { useSearchParams } from 'react-router'
import { toRequestError, type RequestError } from '@/api/request-error'
import { FormField } from '@/components/form-field'
import { MarkdownContent } from '@/components/markdown-content'
import { ErrorState, LoadingState } from '@/components/states'
import { Button } from '@/components/ui/button'
import { Checkbox } from '@/components/ui/checkbox'
import { Label } from '@/components/ui/label'
import { NativeSelect } from '@/components/ui/native-select'
import { Textarea } from '@/components/ui/textarea'
import { useRefreshGrants } from '@/features/access/use-access'
import { incidentKeys, type Incident } from '@/features/incidents/incident-api'
import { statusLabel, userLabel } from '@/features/incidents/incident-labels'
import { ServerError } from '@/features/incidents/new-incident-page'
import { chatKeys, fetchChatModels, modelLabels } from '@/features/project-chat/chat-api'
import { useCurrentUser, useSession } from '@/features/session/session-context'
import { logDebug } from '@/lib/logger'
import {
  fetchDefaultSession,
  fetchSession,
  fetchSessions,
  investigationKeys,
  sendFirstMessage,
  sendMessage,
  streamFirstMessage,
  streamMessage,
  type InvestigationMessage,
  type InvestigationSession,
} from './investigation-api'
import { SessionBar, SessionModelPicker, SessionTitle } from './investigation-sessions'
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
        <Conversation key={incident.id} incident={incident} />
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

/** The chat shown while the link names none: the default chat, saved or not yet. */
const DEFAULT_CHAT = 'default'

/**
 * A streamed reply on its way: the prompt that was sent, the text so far, and the last
 * saved sequence before the Send, so the turn's saved pair stays hidden while it is shown live.
 */
type LiveReply = { prompt: string; modelId: string; text: string; after: number }

/** A Send on its way in one chat: Stop aborts it, and a streamed reply is shown live. */
type ActiveReply = { controller: AbortController; live: LiveReply | null }

/**
 * One Send, bound to the chat and the visit it started in. It changes that chat's reply,
 * and the draft only while the same visit is shown: a late outcome never reaches another chat.
 */
type SendScope = {
  signal: AbortSignal
  showLive: (live: LiveReply) => void
  addText: (text: string) => void
  clearPrompt: () => void
  fail: (failure: RequestError) => void
  /** The Send is settled and the conversation reloaded: the chat is free again. */
  end: () => void
}

/**
 * The draft, the last failed Send and the reply on its way in the chat shown. They are
 * kept here so they survive the first Send creating the default chat, and so leaving the
 * conversation stops the reply.
 */
type Draft = {
  prompt: string
  setPrompt: (prompt: string) => void
  failure: RequestError | null
  isStreaming: boolean
  setStreaming: (isStreaming: boolean) => void
  /** The reply on its way in the chat shown, if any. */
  reply: ActiveReply | null
  /** Starts a Send in the chat shown. */
  begin: () => SendScope
}

/** The draft of one visit to a chat. Every visit starts empty. */
type Composition = { chatKey: string; visit: number; prompt: string; failure: RequestError | null }

function Conversation({ incident }: { incident: Incident }) {
  const session = useSession()
  const user = useCurrentUser()

  // ?sessionId= links to one chat; without it, the default chat opens.
  const [searchParams, setSearchParams] = useSearchParams()
  const selectedId = searchParams.get('sessionId')
  const chatKey = selectedId ?? DEFAULT_CHAT

  const [composition, setComposition] = useState<Composition>({ chatKey, visit: 0, prompt: '', failure: null })
  const [replies, setReplies] = useState<ReadonlyMap<string, ActiveReply>>(new Map())
  const [isStreaming, setStreaming] = useState(true)
  const controllers = useRef(new Set<AbortController>())

  // Opening another chat leaves the draft behind at once, even while that chat loads.
  // The first Send creating the default chat stays in the same visit.
  if (composition.chatKey !== chatKey) {
    setComposition({ chatKey, visit: composition.visit + 1, prompt: '', failure: null })
  }

  useEffect(() => {
    const active = controllers.current
    return () => active.forEach((controller) => controller.abort())
  }, [])

  function begin(): SendScope {
    const { chatKey: key, visit } = composition
    const controller = new AbortController()
    const inVisit = (change: (current: Composition) => Composition) =>
      setComposition((current) => (current.visit === visit ? change(current) : current))
    const inReply = (change: (reply: ActiveReply) => ActiveReply | null) =>
      setReplies((current) => {
        const reply = current.get(key)
        if (reply?.controller !== controller) return current
        const next = new Map(current)
        const changed = change(reply)
        if (changed) next.set(key, changed)
        else next.delete(key)
        return next
      })

    controllers.current.add(controller)
    setReplies((current) => new Map(current).set(key, { controller, live: null }))
    inVisit((current) => ({ ...current, failure: null }))

    return {
      signal: controller.signal,
      showLive: (live) => inReply((reply) => ({ ...reply, live })),
      addText: (text) => {
        // Text arriving after Stop is dropped.
        if (controller.signal.aborted) return
        inReply((reply) => ({ ...reply, live: reply.live && { ...reply.live, text: reply.live.text + text } }))
      },
      clearPrompt: () => inVisit((current) => ({ ...current, prompt: '' })),
      fail: (failure) => inVisit((current) => ({ ...current, failure })),
      end: () => {
        controllers.current.delete(controller)
        inReply(() => null)
      },
    }
  }

  const reply = replies.get(chatKey) ?? null
  const draft: Draft = {
    prompt: composition.prompt,
    setPrompt: (prompt) => setComposition((current) => ({ ...current, prompt })),
    failure: composition.failure,
    isStreaming,
    setStreaming,
    reply,
    begin,
  }

  const defaultSession = useQuery({
    queryKey: investigationKeys.session(user.id, incident.projectId, incident.id),
    queryFn: ({ signal }) => fetchDefaultSession(session, incident.projectId, incident.id, signal),
  })
  const canCreate = incident.actions.canSendInvestigationMessage && incident.status === 'INVESTIGATING'
  const sessions = useQuery({
    queryKey: investigationKeys.sessions(user.id, incident.projectId, incident.id),
    queryFn: ({ signal }) => fetchSessions(session, incident.projectId, incident.id, signal),
  })
  const selected = useQuery({
    queryKey: investigationKeys.sessionById(user.id, incident.projectId, incident.id, selectedId ?? ''),
    queryFn: ({ signal }) => fetchSession(session, incident.projectId, incident.id, selectedId!, signal),
    enabled: selectedId !== null,
  })
  const current = selectedId === null ? defaultSession : selected
  const shownId = current.data?.id ?? null

  function select(sessionId: string | null) {
    setSearchParams((params) => {
      const next = new URLSearchParams(params)
      if (sessionId === null) next.delete('sessionId')
      else next.set('sessionId', sessionId)
      return next
    })
  }

  const bar = (
    <SessionBar
      incident={incident}
      list={sessions}
      selectedId={shownId}
      onSelect={select}
      canCreate={canCreate}
      isBusy={reply !== null}
    />
  )

  if (current.status === 'pending') return <LoadingState label="Loading the conversation…" />
  if (current.status === 'error') {
    const error = toRequestError(current.error)
    if (selectedId !== null && error.status === 404) {
      return (
        <div className="flex min-w-0 flex-col gap-3">
          {bar}
          <p className="text-sm text-muted-foreground">This chat was not found in this incident.</p>
          <Button type="button" variant="outline" className="self-start" onClick={() => select(null)}>
            Open the default chat
          </Button>
        </div>
      )
    }
    return (
      <ErrorState
        title="We couldn't load the conversation"
        error={error}
        onRetry={error.isRetryable ? () => void current.refetch() : undefined}
      />
    )
  }

  if (!current.data) {
    if (incident.actions.canSendInvestigationMessage) {
      return (
        <div className="flex min-w-0 flex-col gap-3">
          {bar}
          <FirstMessageForm incident={incident} draft={draft} />
        </div>
      )
    }
    return <p className="text-sm text-muted-foreground">{noConversationText(incident)}</p>
  }
  return (
    <div className="flex min-w-0 flex-col gap-3">
      {bar}
      <SavedConversation key={current.data.id} incident={incident} investigationSession={current.data} draft={draft} />
    </div>
  )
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
  const send = useSendMessage(incident, draft, modelId, (signal, onText) => {
    const message = { modelId, prompt, incidentVersion: incident.version }
    return draft.isStreaming
      ? streamFirstMessage(session, incident.projectId, incident.id, message, signal, onText)
      : sendFirstMessage(session, incident.projectId, incident.id, message, signal)
  })
  const isPending = draft.reply !== null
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
  const canSend = modelId !== '' && prompt.trim() !== '' && !isPending

  function submit(event: FormEvent) {
    event.preventDefault()
    if (!canSend) return
    logDebug('user.action', { action: 'send-message', projectId: incident.projectId, incidentId: incident.id, streaming: draft.isStreaming })
    send.mutate({ after: 0, scope: draft.begin() }, {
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
            <NativeSelect value={modelId} disabled={isPending} onChange={(event) => setModelId(event.target.value)}>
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
      {draft.reply?.live && (
        <ol aria-label="Conversation" className="flex min-w-0 flex-col gap-2">
          <LiveTurn live={draft.reply.live} />
        </ol>
      )}
      <Composer
        incident={incident}
        draft={draft}
        isPending={isPending}
        canSend={canSend}
        submitLabel={isOpen ? 'Send and Start Investigation' : 'Send'}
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
  const { isChecking, checkReply } = useReplyCheck(incident, investigationSession)
  const send = useSendMessage(incident, draft, investigationSession.modelId, (signal, onText) => {
    const message = { prompt, version: investigationSession.version }
    const { projectId, id } = incident
    return draft.isStreaming
      ? streamMessage(session, projectId, id, investigationSession.id, message, signal, onText)
      : sendMessage(session, projectId, id, investigationSession.id, message, signal)
  })
  const pending = messages.messages.find((message) => message.status === 'PENDING')
  // While a reply is shown live, its saved pair stays hidden, even once the reload has it complete.
  const live = draft.reply?.live ?? null
  const shown = live ? messages.messages.filter((message) => message.sequence <= live.after) : messages.messages
  // While a check is on its way, Send waits until the incident and session confirm it is still allowed.
  const isPending = draft.reply !== null || pending !== undefined || isChecking
  const isActive = incident.status === 'INVESTIGATING'
  const canWrite = incident.actions.canSendInvestigationMessage && isActive && investigationSession.modelAvailable
  const canSend = canWrite && prompt.trim() !== '' && !isPending

  function submit(event: FormEvent) {
    event.preventDefault()
    if (!canSend) return
    logDebug('user.action', {
      action: 'send-message',
      projectId: incident.projectId,
      incidentId: incident.id,
      sessionId: investigationSession.id,
      streaming: draft.isStreaming,
    })
    send.mutate({ after: messages.messages.at(-1)?.sequence ?? 0, scope: draft.begin() })
  }

  const creator = investigationSession.createdBy.id === user.id ? 'You' : userLabel(investigationSession.createdBy)
  const canEdit = incident.actions.canSendInvestigationMessage && isActive

  return (
    <div className="flex min-w-0 flex-col gap-3">
      <SessionTitle incident={incident} investigationSession={investigationSession} canEdit={canEdit} />
      <SessionModelPicker
        incident={incident}
        investigationSession={investigationSession}
        canEdit={canEdit}
        isBusy={isPending}
      />
      {!investigationSession.modelAvailable && (
        <p role="status" className="flex items-start gap-2 rounded-md border border-amber-200 bg-amber-50 p-2 text-sm text-amber-950">
          <Info aria-hidden="true" className="mt-0.5 size-4 shrink-0" />
          {canEdit
            ? 'This model is no longer available. Choose another model to keep chatting; the history stays as it is.'
            : 'This model is no longer available. The conversation stays readable, but no new message can be sent.'}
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
            {shown.map((message) => (
              <MessageItem key={message.id} message={message} author={creator} />
            ))}
            {live && <LiveTurn live={live} />}
          </ol>
          {pending && draft.reply === null && (
            <Button
              type="button"
              variant="outline"
              size="sm"
              className="self-start"
              disabled={isChecking}
              onClick={() => void checkReply()}
            >
              {isChecking ? 'Checking…' : 'Check for the reply'}
            </Button>
          )}
        </div>
      )}

      {canWrite ? (
        <form className="flex min-w-0 flex-col gap-3" onSubmit={submit}>
          <Composer
            incident={incident}
            sessionId={investigationSession.id}
            draft={draft}
            isPending={isPending}
            canSend={canSend}
            submitLabel="Send"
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

/**
 * Check for the reply: reloads the saved reply, the session and the incident together, so a
 * reply that ended elsewhere shows without another Send, and Send returns only if still allowed.
 */
function useReplyCheck(incident: Incident, investigationSession: InvestigationSession) {
  const queryClient = useQueryClient()
  const user = useCurrentUser()
  const [isChecking, setChecking] = useState(false)

  async function checkReply() {
    const { projectId, id: incidentId } = incident
    const exactKeys = [
      incidentKeys.details(user.id, projectId, incidentId),
      investigationKeys.session(user.id, projectId, incidentId),
      investigationKeys.sessionById(user.id, projectId, incidentId, investigationSession.id),
    ]
    const messagesKey = investigationKeys.messages(user.id, projectId, incidentId, investigationSession.id)

    setChecking(true)
    try {
      await Promise.all([
        ...exactKeys.map((queryKey) => queryClient.invalidateQueries({ queryKey, exact: true })),
        queryClient.invalidateQueries({ queryKey: messagesKey }),
      ])
    } finally {
      setChecking(false)
    }
  }

  return { isChecking, checkReply }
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
      {(message.status === 'COMPLETE' || (message.status !== 'PENDING' && message.content !== '')) &&
        (isUser ? (
          <p className="whitespace-pre-wrap [overflow-wrap:anywhere]">{message.content}</p>
        ) : (
          <MarkdownContent text={message.content} />
        ))}
      {message.status === 'PENDING' && (
        <p className="flex items-center gap-2 text-muted-foreground">
          <LoaderCircle aria-hidden="true" className="size-4 animate-spin" />
          Waiting for the reply…
        </p>
      )}
      {message.status === 'FAILED' && (
        <p className="text-destructive">
          {message.content === ''
            ? 'No reply: the model failed or did not answer in time. You can send again.'
            : 'The reply failed before it finished. You can send again.'}
        </p>
      )}
      {message.status === 'INTERRUPTED' && (
        <p className="text-muted-foreground">
          {message.content === ''
            ? 'No reply: it was stopped, or the investigation ended, before the model answered.'
            : 'Stopped before it finished.'}
        </p>
      )}
    </li>
  )
}

/** The turn being sent: the prompt as plain text, and the reply rendered as it arrives. */
function LiveTurn({ live }: { live: LiveReply }) {
  return (
    <>
      <li className="flex min-w-0 flex-col gap-1 rounded-md border bg-muted/40 p-3 text-sm" aria-label="Message from You">
        <span className="text-xs text-muted-foreground">You</span>
        <p className="whitespace-pre-wrap [overflow-wrap:anywhere]">{live.prompt}</p>
      </li>
      <li className="flex min-w-0 flex-col gap-1 rounded-md border bg-white p-3 text-sm" aria-label="Reply" aria-busy="true">
        <span className="text-xs text-muted-foreground [overflow-wrap:anywhere]">Reply from {live.modelId}</span>
        {live.text === '' ? (
          <p className="flex items-center gap-2 text-muted-foreground">
            <LoaderCircle aria-hidden="true" className="size-4 animate-spin" />
            Waiting for the first words…
          </p>
        ) : (
          <MarkdownContent text={live.text} />
        )}
      </li>
    </>
  )
}

function Composer({
  incident,
  sessionId,
  draft,
  isPending,
  canSend,
  submitLabel,
}: {
  incident: Incident
  /** The chat replying, once it is saved. */
  sessionId?: string
  draft: Draft
  isPending: boolean
  canSend: boolean
  submitLabel: string
}) {
  const streamingId = useId()
  const { failure, reply } = draft
  const live = reply?.live ?? null

  function stop() {
    logDebug('user.action', { action: 'stop-reply', projectId: incident.projectId, incidentId: incident.id, sessionId })
    reply?.controller.abort()
  }

  return (
    <>
      <FormField label="Message">
        <Textarea
          rows={4}
          value={draft.prompt}
          disabled={isPending}
          onChange={(event) => draft.setPrompt(event.target.value)}
        />
      </FormField>
      {failure && (
        <div role="alert" className="text-sm [overflow-wrap:anywhere] text-destructive">
          <ServerError message={failureMessage(failure)} requestId={failure.requestId} />
        </div>
      )}
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex items-center gap-2">
          <Checkbox
            id={streamingId}
            checked={draft.isStreaming}
            disabled={isPending}
            onChange={(event) => draft.setStreaming(event.target.checked)}
          />
          <Label htmlFor={streamingId}>Show the reply as it is written</Label>
        </div>
        <div className="flex flex-wrap items-center justify-end gap-2">
          {isPending && (
            <span role="status" className="text-sm text-muted-foreground">
              {live ? 'Writing the reply…' : 'Waiting for the reply…'}
            </span>
          )}
          {live && (
            <Button type="button" variant="outline" onClick={stop}>
              <Square aria-hidden="true" />
              Stop
            </Button>
          )}
          <Button type="submit" disabled={!canSend}>
            <Send aria-hidden="true" />
            {submitLabel}
          </Button>
        </div>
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

/** A Send from the chat shown: the last saved sequence before it, and the chat and visit it belongs to. */
type SendRequest = { after: number; scope: SendScope }

/**
 * A Send that is never retried. Whatever happens, the incident and its conversation are
 * reloaded before another Send is offered, so a conflict, a lost response or a Stop shows
 * what was actually saved. The chat stays busy, and a streamed reply is shown live, until
 * that reload is done, even if the investigator has moved to another chat meanwhile.
 */
function useSendMessage(
  incident: Incident,
  draft: Draft,
  modelId: string,
  send: (signal: AbortSignal, onText: (text: string) => void) => Promise<unknown>,
) {
  const queryClient = useQueryClient()
  const user = useCurrentUser()
  const refreshGrants = useRefreshGrants()

  const refresh = () =>
    Promise.all([
      queryClient.invalidateQueries({ queryKey: incidentKeys.incident(user.id, incident.projectId, incident.id) }),
      queryClient.invalidateQueries({ queryKey: incidentKeys.lists(user.id, incident.projectId) }),
    ])

  return useMutation({
    mutationFn: async ({ after, scope }: SendRequest) => {
      if (draft.isStreaming) scope.showLive({ prompt: draft.prompt, modelId, text: '', after })
      await send(scope.signal, scope.addText)
    },
    retry: false,
    onSuccess: async (_message, { scope }) => {
      scope.clearPrompt()
      await refresh()
      scope.end()
    },
    onError: async (error, { scope }) => {
      const failure = toRequestError(error)
      // Stop is not a failure: the saved conversation shows where the reply stopped.
      if (failure.kind === 'cancelled') scope.clearPrompt()
      else scope.fail(failure)
      if (failure.kind === 'forbidden' || failure.apiError?.code === 'REPLY_INTERRUPTED') void refreshGrants()
      await refresh()
      scope.end()
    },
  })
}
