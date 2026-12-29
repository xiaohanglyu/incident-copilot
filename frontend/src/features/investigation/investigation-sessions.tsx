import { useMutation, useQuery, useQueryClient, type UseQueryResult } from '@tanstack/react-query'
import { Pencil, Plus } from 'lucide-react'
import { useId, useState, type FormEvent } from 'react'
import { toRequestError, type RequestError } from '@/api/request-error'
import { FormField } from '@/components/form-field'
import { ErrorState } from '@/components/states'
import { Button } from '@/components/ui/button'
import {
  Dialog,
  DialogClose,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { NativeSelect } from '@/components/ui/native-select'
import type { Incident } from '@/features/incidents/incident-api'
import { formatDateTime } from '@/features/incidents/incident-labels'
import { ServerError } from '@/features/incidents/new-incident-page'
import { chatKeys, fetchChatModels, modelLabels } from '@/features/project-chat/chat-api'
import { useCurrentUser, useSession } from '@/features/session/session-context'
import { logDebug } from '@/lib/logger'
import {
  createSession,
  investigationKeys,
  updateSession,
  type InvestigationSession,
  type SessionChange,
} from './investigation-api'

/** The longest title the server accepts. */
const MAX_TITLE_LENGTH = 120

/**
 * What to call each session in the selector: its title, plus when it was created and the
 * end of its ID when another session has the same title. The end, because a UUIDv7
 * starts with its creation time and sessions made together share a prefix.
 */
export function sessionLabels(sessions: InvestigationSession[]): Map<string, string> {
  const counts = new Map<string, number>()
  for (const session of sessions) counts.set(session.title, (counts.get(session.title) ?? 0) + 1)
  return new Map(
    sessions.map((session) => [
      session.id,
      (counts.get(session.title) ?? 0) > 1
        ? `${session.title} · ${formatDateTime(session.createdAt)} · ${session.id.slice(-6)}`
        : session.title,
    ]),
  )
}

/** The higher version of the same session, so an older read never replaces a confirmed change. */
function newerSession(cached: InvestigationSession | null | undefined, confirmed: InvestigationSession) {
  return cached?.id === confirmed.id && cached.version > confirmed.version ? cached : confirmed
}

/** The list with the confirmed session in it: replaced where it is, or added first as the newest. */
function withSession(sessions: InvestigationSession[], confirmed: InvestigationSession) {
  if (!sessions.some((session) => session.id === confirmed.id)) return [confirmed, ...sessions]
  return sessions.map((session) => (session.id === confirmed.id ? newerSession(session, confirmed) : session))
}

/**
 * Shows a session the server confirmed at once: reads of it still on their way are
 * dropped, and only the list of chats is reloaded, in the background.
 */
function useConfirmedSession(incident: Incident) {
  const user = useCurrentUser()
  const queryClient = useQueryClient()

  return async (confirmed: InvestigationSession) => {
    const byIdKey = investigationKeys.sessionById(user.id, incident.projectId, incident.id, confirmed.id)
    const defaultKey = investigationKeys.session(user.id, incident.projectId, incident.id)
    const listKey = investigationKeys.sessions(user.id, incident.projectId, incident.id)
    const shownKeys = confirmed.isDefault ? [byIdKey, defaultKey] : [byIdKey]

    await Promise.all(shownKeys.map((queryKey) => queryClient.cancelQueries({ queryKey, exact: true })))
    for (const queryKey of shownKeys) {
      queryClient.setQueryData<InvestigationSession | null>(queryKey, (cached) => newerSession(cached, confirmed))
    }

    queryClient.setQueryData<InvestigationSession[]>(listKey, (sessions) => sessions && withSession(sessions, confirmed))
    void queryClient.invalidateQueries({ queryKey: listKey, exact: true })
  }
}

/** The states of the list of chats that the selector shows. */
export type SessionList = Pick<UseQueryResult<InvestigationSession[]>, 'status' | 'data' | 'error' | 'isFetching' | 'refetch'>

/** Switching between the incident's chats, and New Chat for the investigator. */
export function SessionBar({
  incident,
  list,
  selectedId,
  onSelect,
  canCreate,
  isBusy,
}: {
  incident: Incident
  /** A failed list hides the selector and offers a retry; the conversation stays readable. */
  list: SessionList
  selectedId: string | null
  onSelect: (sessionId: string) => void
  canCreate: boolean
  /** A reply is on its way: it must finish or be stopped first. */
  isBusy: boolean
}) {
  const selectId = useId()
  const [isCreating, setCreating] = useState(false)
  const sessions = list.status === 'success' && list.data ? list.data : []
  const labels = sessionLabels(sessions)
  if (list.status === 'success' && sessions.length === 0 && !canCreate) return null
  const listError = list.status === 'error' ? toRequestError(list.error) : null

  return (
    <div className="flex min-w-0 flex-wrap items-end gap-2">
      {sessions.length > 0 && (
        <div className="flex min-w-0 flex-1 basis-56 flex-col gap-1">
          <Label htmlFor={selectId}>Chat</Label>
          <NativeSelect
            id={selectId}
            value={selectedId ?? ''}
            disabled={isBusy}
            aria-busy={list.isFetching}
            onChange={(event) => onSelect(event.target.value)}
          >
            {selectedId === null && <option value="">Choose a chat…</option>}
            {sessions.map((session) => (
              <option key={session.id} value={session.id}>
                {labels.get(session.id)}
              </option>
            ))}
          </NativeSelect>
        </div>
      )}
      {list.status === 'pending' && <p className="flex-1 basis-56 text-sm text-muted-foreground">Loading chats…</p>}
      {listError && (
        <div className="min-w-0 basis-full">
          <ErrorState
            title="We couldn't load the chats"
            error={listError}
            onRetry={listError.isRetryable ? () => void list.refetch() : undefined}
          />
        </div>
      )}
      {canCreate && (
        <Button type="button" variant="outline" disabled={isBusy} onClick={() => setCreating(true)}>
          <Plus aria-hidden="true" />
          New Chat
        </Button>
      )}
      {isBusy && <p className="basis-full text-xs text-muted-foreground">Finish or stop the reply to change chats.</p>}
      {isCreating && <NewChatDialog incident={incident} onCreated={onSelect} onClose={() => setCreating(false)} />}
    </div>
  )
}

/** New Chat: a model and an optional title. Nothing is sent to the model until the first message. */
function NewChatDialog({
  incident,
  onCreated,
  onClose,
}: {
  incident: Incident
  onCreated: (sessionId: string) => void
  onClose: () => void
}) {
  const session = useSession()
  const user = useCurrentUser()
  const queryClient = useQueryClient()
  const [modelId, setModelId] = useState('')
  const [title, setTitle] = useState('')
  const models = useQuery({
    queryKey: chatKeys.models(user.id, incident.projectId),
    queryFn: ({ signal }) => fetchChatModels(session, incident.projectId, signal),
  })
  const sessionsKey = investigationKeys.sessions(user.id, incident.projectId, incident.id)
  const confirm = useConfirmedSession(incident)
  const create = useMutation({
    mutationFn: () =>
      createSession(session, incident.projectId, incident.id, { modelId, ...(title.trim() ? { title: title.trim() } : {}) }),
    retry: false,
    onSuccess: async (created) => {
      await confirm(created)
      onCreated(created.id)
      onClose()
    },
    // Whether or not it was created, the list shows what was saved. Nothing is tried again.
    onError: () => queryClient.invalidateQueries({ queryKey: sessionsKey, exact: true }),
  })
  const failure = create.error ? toRequestError(create.error) : null
  const labels = modelLabels(models.data ?? [])

  function submit(event: FormEvent) {
    event.preventDefault()
    if (modelId === '' || create.isPending) return
    logDebug('user.action', { action: 'create-session', projectId: incident.projectId, incidentId: incident.id })
    create.mutate()
  }

  return (
    <Dialog open onOpenChange={(open) => !open && onClose()}>
      <DialogContent className="max-h-[90vh] overflow-y-auto">
        <DialogHeader>
          <DialogTitle>New Chat</DialogTitle>
          <DialogDescription>
            A separate conversation about this incident, with its own model and history. Other chats are not sent with it.
          </DialogDescription>
        </DialogHeader>
        <form className="flex flex-col gap-4" onSubmit={submit}>
          <FormField label="Model">
            <NativeSelect value={modelId} disabled={models.status !== 'success'} onChange={(event) => setModelId(event.target.value)}>
              <option value="">{models.status === 'pending' ? 'Loading models…' : 'Choose a model…'}</option>
              {(models.data ?? []).map((model) => (
                <option key={model.id} value={model.id}>
                  {labels.get(model.id)}
                </option>
              ))}
            </NativeSelect>
          </FormField>
          {models.status === 'success' && models.data.length === 0 && (
            <p className="text-sm text-muted-foreground">No models are available. An admin can add or enable models.</p>
          )}
          {models.status === 'error' && <p className="text-sm text-destructive">We couldn't load the models.</p>}
          <FormField label="Title (optional)">
            <Input value={title} maxLength={MAX_TITLE_LENGTH} placeholder="New Chat" onChange={(event) => setTitle(event.target.value)} />
          </FormField>
          {failure && (
            <div role="alert" className="text-sm [overflow-wrap:anywhere] text-destructive">
              <ServerError message={creationFailureMessage(failure)} requestId={failure.requestId} />
            </div>
          )}
          <DialogFooter>
            <DialogClose asChild>
              <Button type="button" variant="outline">
                Cancel
              </Button>
            </DialogClose>
            <Button type="submit" disabled={modelId === '' || create.isPending}>
              {create.isPending ? 'Creating…' : 'Create chat'}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}

function creationFailureMessage(failure: RequestError) {
  if (failure.kind === 'network') {
    return "We couldn't tell whether the chat was created. The list of chats was reloaded: check it before creating another."
  }
  return failure.message
}

/**
 * Saves a rename or a model change. The saved session shows at once; after a failure the
 * session is reloaded, so a conflict shows what is actually saved. Messages are not reloaded.
 */
function useSessionChange(incident: Incident, investigationSession: InvestigationSession, onDone: () => void) {
  const session = useSession()
  const user = useCurrentUser()
  const queryClient = useQueryClient()
  const confirm = useConfirmedSession(incident)
  const { projectId, id: incidentId } = incident
  const reloadKeys = [
    investigationKeys.sessionById(user.id, projectId, incidentId, investigationSession.id),
    investigationKeys.session(user.id, projectId, incidentId),
    investigationKeys.sessions(user.id, projectId, incidentId),
  ]
  const reload = () => Promise.all(reloadKeys.map((queryKey) => queryClient.invalidateQueries({ queryKey, exact: true })))

  return useMutation({
    mutationFn: (change: SessionChange) =>
      updateSession(session, incident.projectId, incident.id, investigationSession.id, change),
    retry: false,
    onSuccess: async (updated) => {
      await confirm(updated)
      onDone()
    },
    onError: () => reload(),
  })
}

/** The chat's title, renamed in place by the investigator. */
export function SessionTitle({
  incident,
  investigationSession,
  canEdit,
}: {
  incident: Incident
  investigationSession: InvestigationSession
  canEdit: boolean
}) {
  const [title, setTitle] = useState<string | null>(null)
  const rename = useSessionChange(incident, investigationSession, () => setTitle(null))
  const failure = rename.error ? toRequestError(rename.error) : null

  function submit(event: FormEvent) {
    event.preventDefault()
    if (title === null || title.trim() === '' || rename.isPending) return
    logDebug('user.action', {
      action: 'rename-session',
      projectId: incident.projectId,
      incidentId: incident.id,
      sessionId: investigationSession.id,
    })
    rename.mutate({ version: investigationSession.version, title: title.trim() })
  }

  if (title === null) {
    return (
      <div className="flex min-w-0 items-center gap-2">
        <h4 className="min-w-0 font-medium [overflow-wrap:anywhere]">{investigationSession.title}</h4>
        {canEdit && (
          <Button
            type="button"
            variant="ghost"
            size="sm"
            aria-label={`Rename ${investigationSession.title}`}
            onClick={() => {
              rename.reset()
              setTitle(investigationSession.title)
            }}
          >
            <Pencil aria-hidden="true" />
            Rename
          </Button>
        )}
      </div>
    )
  }

  return (
    <form className="flex min-w-0 flex-col gap-2" onSubmit={submit}>
      <div className="flex min-w-0 flex-wrap items-center gap-2">
        <Input
          aria-label="Chat title"
          className="min-w-0 flex-1 basis-48"
          value={title}
          maxLength={MAX_TITLE_LENGTH}
          autoFocus
          onChange={(event) => setTitle(event.target.value)}
          onKeyDown={(event) => event.key === 'Escape' && setTitle(null)}
        />
        <Button type="submit" size="sm" disabled={title.trim() === '' || rename.isPending}>
          {rename.isPending ? 'Saving…' : 'Save'}
        </Button>
        <Button type="button" size="sm" variant="outline" onClick={() => setTitle(null)}>
          Cancel
        </Button>
      </div>
      {failure && <ChangeFailure failure={failure} />}
    </form>
  )
}

/**
 * The chat's model. The investigator may choose another for later turns; earlier replies
 * keep their own labels. A model that is no longer available shows by ID until replaced.
 */
export function SessionModelPicker({
  incident,
  investigationSession,
  canEdit,
  isBusy,
}: {
  incident: Incident
  investigationSession: InvestigationSession
  canEdit: boolean
  /** A reply is pending: the model cannot change until it ends. */
  isBusy: boolean
}) {
  const session = useSession()
  const user = useCurrentUser()
  const selectId = useId()
  const [modelId, setModelId] = useState(investigationSession.modelId)
  const models = useQuery({
    queryKey: chatKeys.models(user.id, incident.projectId),
    queryFn: ({ signal }) => fetchChatModels(session, incident.projectId, signal),
    enabled: canEdit,
  })
  const change = useSessionChange(incident, investigationSession, () => undefined)
  const failure = change.error ? toRequestError(change.error) : null

  if (!canEdit) {
    return (
      <p className="text-sm text-muted-foreground">
        Model: <span className="font-mono [overflow-wrap:anywhere]">{investigationSession.modelId}</span>
      </p>
    )
  }

  const labels = modelLabels(models.data ?? [])
  const isListed = labels.has(investigationSession.modelId)

  function submit(event: FormEvent) {
    event.preventDefault()
    if (modelId === investigationSession.modelId || change.isPending || isBusy) return
    logDebug('user.action', {
      action: 'change-session-model',
      projectId: incident.projectId,
      incidentId: incident.id,
      sessionId: investigationSession.id,
    })
    change.mutate({ version: investigationSession.version, modelId })
  }

  return (
    <form className="flex min-w-0 flex-col gap-2" onSubmit={submit}>
      <div className="flex min-w-0 flex-wrap items-end gap-2">
        <div className="flex min-w-0 flex-1 basis-56 flex-col gap-1">
          <Label htmlFor={selectId}>Model</Label>
          <NativeSelect id={selectId} value={modelId} disabled={isBusy || change.isPending} onChange={(event) => setModelId(event.target.value)}>
            {!isListed && <option value={investigationSession.modelId}>No longer available ({investigationSession.modelId})</option>}
            {(models.data ?? []).map((model) => (
              <option key={model.id} value={model.id}>
                {labels.get(model.id)}
              </option>
            ))}
          </NativeSelect>
        </div>
        <Button type="submit" variant="outline" disabled={modelId === investigationSession.modelId || change.isPending || isBusy}>
          {change.isPending ? 'Changing…' : 'Change model'}
        </Button>
      </div>
      <p className="text-xs text-muted-foreground">A new model answers the next messages. Earlier replies keep their model.</p>
      {failure && <ChangeFailure failure={failure} />}
    </form>
  )
}

function ChangeFailure({ failure }: { failure: RequestError }) {
  const code = failure.apiError?.code
  const message =
    code === 'INVESTIGATION_SESSION_VERSION_CONFLICT'
      ? 'The chat changed since you loaded it. It was reloaded: try again.'
      : code === 'REPLY_PENDING'
        ? 'A reply is still on its way. Wait for it or stop it, then change the model.'
        : failure.message
  return (
    <div role="alert" className="text-sm [overflow-wrap:anywhere] text-destructive">
      <ServerError message={message} requestId={failure.requestId} />
    </div>
  )
}
