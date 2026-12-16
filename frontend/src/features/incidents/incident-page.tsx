import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { ArrowLeft, Info, Pencil } from 'lucide-react'
import { useId, useState, type FormEvent } from 'react'
import { Link, useParams } from 'react-router'
import { toast } from 'sonner'
import { toRequestError, type RequestError } from '@/api/request-error'
import { PaginationControls } from '@/components/pagination-controls'
import { EmptyState, ErrorState, LoadingState } from '@/components/states'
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
import { Label } from '@/components/ui/label'
import { Textarea } from '@/components/ui/textarea'
import { AccessDenied, RequirePermission } from '@/features/access/access-denied'
import { useRefreshGrants } from '@/features/access/use-access'
import { useCurrentUser, useSession } from '@/features/session/session-context'
import {
  changeIncidentStatus,
  fetchIncident,
  fetchTimeline,
  incidentKeys,
  updateIncident,
  type Incident,
  type IncidentDraft,
  type TransitionAction,
} from './incident-api'
import { draftOf, IncidentForm } from './incident-form'
import {
  blockerMessage,
  describeEvent,
  formatDateTime,
  IncidentStatusBadge,
  SeverityBadge,
  TRANSITION_LABELS,
  userLabel,
} from './incident-labels'
import { ServerError } from './new-incident-page'

const TIMELINE_PAGE_SIZE = 20

export function IncidentPage() {
  const { projectId, incidentId } = useParams() as { projectId: string; incidentId: string }
  return (
    <RequirePermission permission="VIEW_INCIDENT" projectId={projectId}>
      <IncidentWorkspace projectId={projectId} incidentId={incidentId} />
    </RequirePermission>
  )
}

/** The incident workspace. Every read checks access again, so a direct link works the same. */
function IncidentWorkspace({ projectId, incidentId }: { projectId: string; incidentId: string }) {
  const session = useSession()
  const user = useCurrentUser()
  const incident = useQuery({
    queryKey: incidentKeys.details(user.id, projectId, incidentId),
    queryFn: ({ signal }) => fetchIncident(session, projectId, incidentId, signal),
  })

  if (incident.status === 'pending') return <LoadingState label="Loading incident…" />
  if (incident.status === 'error') {
    const error = toRequestError(incident.error)
    if (error.kind === 'forbidden') return <AccessDenied />
    if (error.status === 404) {
      return (
        <EmptyState title="Incident not found">
          It may be in another project, or the link may be wrong.{' '}
          <Link className="underline" to={`/projects/${projectId}/incidents`}>
            Back to incidents
          </Link>
        </EmptyState>
      )
    }
    return <ErrorState error={error} onRetry={error.isRetryable ? () => void incident.refetch() : undefined} />
  }

  return (
    <div className="flex min-w-0 flex-col gap-4">
      <Link
        to={`/projects/${projectId}/incidents`}
        className="flex w-fit items-center gap-1 text-sm text-muted-foreground hover:underline"
      >
        <ArrowLeft aria-hidden="true" className="size-4" />
        Incidents
      </Link>
      <IncidentHeader incident={incident.data} />
      <div className="grid min-w-0 grid-cols-1 gap-4 lg:grid-cols-[minmax(0,3fr)_minmax(0,2fr)]">
        <InvestigationArea incident={incident.data} />
        <div className="flex min-w-0 flex-col gap-4">
          <ReportedDetails incident={incident.data} />
          <Timeline projectId={projectId} incidentId={incidentId} />
        </div>
      </div>
    </div>
  )
}

type OpenDialog = { kind: 'edit' } | { kind: 'transition'; action: TransitionAction }

/** Number, severity, status and title, with Edit and the lifecycle actions this user may take. */
function IncidentHeader({ incident }: { incident: Incident }) {
  const [dialog, setDialog] = useState<OpenDialog | null>(null)
  const blocked = incident.actions.transitions.filter((action) => action.blockedBy)
  const close = () => setDialog(null)

  return (
    <header className="flex min-w-0 flex-col gap-3 rounded-lg border bg-white p-4">
      <div className="flex min-w-0 flex-col gap-3 md:flex-row md:items-start md:justify-between">
        <div className="flex min-w-0 flex-col gap-2">
          <div className="flex flex-wrap items-center gap-2">
            <span className="font-mono text-sm text-muted-foreground">{incident.incidentNumber}</span>
            <SeverityBadge severity={incident.severity} />
            <IncidentStatusBadge status={incident.status} />
          </div>
          <h2 className="text-xl font-semibold [overflow-wrap:anywhere]">{incident.title}</h2>
        </div>
        <div className="flex shrink-0 flex-wrap gap-2" aria-label="Incident actions" role="group">
          {incident.actions.canEditDetails && (
            <Button variant="outline" onClick={() => setDialog({ kind: 'edit' })}>
              <Pencil aria-hidden="true" />
              Edit
            </Button>
          )}
          {incident.actions.transitions.map((action) => (
            <Button
              key={action.name}
              variant={action.name === 'REOPEN' || action.name === 'CANCEL' ? 'outline' : 'default'}
              disabled={action.blockedBy !== null}
              aria-describedby={action.blockedBy ? `blocked-${action.name}` : undefined}
              onClick={() => setDialog({ kind: 'transition', action })}
            >
              {TRANSITION_LABELS[action.name]}
            </Button>
          ))}
        </div>
      </div>
      {blocked.map((action) => (
        <p key={action.name} id={`blocked-${action.name}`} className="flex items-start gap-2 text-sm text-muted-foreground">
          <Info aria-hidden="true" className="mt-0.5 size-4 shrink-0" />
          {blockerMessage(action.blockedBy!)}
        </p>
      ))}

      {dialog?.kind === 'edit' && <EditDialog incident={incident} onClose={close} />}
      {dialog?.kind === 'transition' && <TransitionDialog incident={incident} action={dialog.action} onClose={close} />}
    </header>
  )
}

/** Refreshes the incident, its timeline and the lists after a change, or after a conflict. */
function useIncidentRefresh(incident: Incident) {
  const queryClient = useQueryClient()
  const user = useCurrentUser()
  return () =>
    Promise.all([
      queryClient.invalidateQueries({ queryKey: incidentKeys.incident(user.id, incident.projectId, incident.id) }),
      queryClient.invalidateQueries({ queryKey: incidentKeys.lists(user.id, incident.projectId) }),
    ])
}

function useIncidentChange<T>(incident: Incident, change: (value: T) => Promise<Incident>, onDone: () => void) {
  const refresh = useIncidentRefresh(incident)
  const refreshGrants = useRefreshGrants()
  return useMutation({
    mutationFn: change,
    retry: false,
    onSuccess: async () => {
      onDone()
      await refresh()
    },
    onError: (error) => {
      if (toRequestError(error).kind === 'forbidden') void refreshGrants()
    },
  })
}

const CONFLICT_CODES = new Set(['INCIDENT_VERSION_CONFLICT', 'INCIDENT_NOT_EDITABLE', 'INCIDENT_TRANSITION_NOT_ALLOWED'])

/** A failed change, with a reload when the incident changed underneath it. */
function ChangeError({ error, incident, onReloaded }: { error: RequestError; incident: Incident; onReloaded: () => void }) {
  const refresh = useIncidentRefresh(incident)
  const isConflict = CONFLICT_CODES.has(error.apiError?.code ?? '')
  return (
    <div className="flex flex-col items-start gap-2">
      <ServerError message={error.message} requestId={error.requestId} />
      {isConflict && (
        <Button
          type="button"
          variant="outline"
          size="sm"
          onClick={async () => {
            await refresh()
            onReloaded()
          }}
        >
          Reload incident
        </Button>
      )}
    </div>
  )
}

function EditDialog({ incident, onClose }: { incident: Incident; onClose: () => void }) {
  const session = useSession()
  const save = useIncidentChange(
    incident,
    (draft: IncidentDraft) => updateIncident(session, incident.projectId, incident.id, draft, incident.version),
    () => {
      toast.success('Details updated')
      onClose()
    },
  )
  const failure = save.error ? toRequestError(save.error) : null

  return (
    <Dialog open onOpenChange={(open) => !open && onClose()}>
      <DialogContent className="max-h-[90vh] overflow-y-auto">
        <DialogHeader>
          <DialogTitle>Edit details</DialogTitle>
          <DialogDescription>Correct what was reported. The status and investigator stay as they are.</DialogDescription>
        </DialogHeader>
        <IncidentForm
          initial={draftOf(incident)}
          serverError={failure && <ChangeError error={failure} incident={incident} onReloaded={onClose} />}
          onSubmit={(draft) => save.mutate(draft)}
          actions={
            <DialogFooter>
              <DialogClose asChild>
                <Button type="button" variant="outline">
                  Cancel
                </Button>
              </DialogClose>
              <Button type="submit" disabled={save.isPending}>
                {save.isPending ? 'Saving…' : 'Save details'}
              </Button>
            </DialogFooter>
          }
        />
      </DialogContent>
    </Dialog>
  )
}

const TRANSITION_TEXT: Record<TransitionAction['name'], string> = {
  START_INVESTIGATION:
    'The incident moves to Investigating. This changes the status only: it does not start a chat or grant any approvals.',
  CONFIRM_RESOLUTION:
    'Confirm that service has recovered, even if it recovered on its own. The incident moves to Resolved.',
  REOPEN: 'The incident goes back to Investigating. Its history and earlier events stay as they are.',
  CLOSE: 'Closing is final. A closed incident cannot be reopened or edited.',
  CANCEL:
    'Use this for a false alarm, a duplicate, or a report made by mistake. Cancelling is final and needs no postmortem: the incident cannot be reopened or edited, and its history stays as it is. If a real incident recovered on its own, use Confirm Resolution instead.',
}

/** What to say when a required reason is missing. */
const REASON_PROMPTS: Partial<Record<TransitionAction['name'], string>> = {
  REOPEN: 'Say why the incident needs more work.',
  CANCEL: 'Say why the incident is cancelled, such as a false alarm or a duplicate.',
}

function TransitionDialog({ incident, action, onClose }: { incident: Incident; action: TransitionAction; onClose: () => void }) {
  const session = useSession()
  const reasonId = useId()
  const [reason, setReason] = useState('')
  const [reasonError, setReasonError] = useState<string>()
  const label = TRANSITION_LABELS[action.name]
  const change = useIncidentChange(
    incident,
    () =>
      changeIncidentStatus(session, incident.projectId, incident.id, {
        status: action.targetStatus,
        version: incident.version,
        reason,
      }),
    () => {
      toast.success(`${label}: done`)
      onClose()
    },
  )
  const failure = change.error ? toRequestError(change.error) : null

  function submit(event: FormEvent) {
    event.preventDefault()
    if (action.isReasonRequired && reason.trim() === '') {
      setReasonError(REASON_PROMPTS[action.name] ?? 'Give a reason.')
      return
    }
    setReasonError(undefined)
    change.mutate(undefined)
  }

  return (
    <Dialog open onOpenChange={(open) => !open && onClose()}>
      <DialogContent>
        <form noValidate onSubmit={submit} className="flex flex-col gap-4">
          <DialogHeader>
            <DialogTitle>{label}</DialogTitle>
            <DialogDescription>{TRANSITION_TEXT[action.name]}</DialogDescription>
          </DialogHeader>
          <div className="flex flex-col gap-1.5">
            <Label htmlFor={reasonId}>{action.isReasonRequired ? 'Reason' : 'Note (optional)'}</Label>
            <Textarea
              id={reasonId}
              rows={3}
              value={reason}
              aria-invalid={reasonError ? true : undefined}
              aria-describedby={reasonError ? `${reasonId}-error` : undefined}
              onChange={(event) => setReason(event.target.value)}
            />
            {reasonError && (
              <p id={`${reasonId}-error`} className="text-sm text-destructive">
                {reasonError}
              </p>
            )}
          </div>
          {failure && (
            <div role="alert" className="text-sm [overflow-wrap:anywhere] text-destructive">
              <ChangeError error={failure} incident={incident} onReloaded={onClose} />
            </div>
          )}
          <DialogFooter>
            <DialogClose asChild>
              <Button type="button" variant="outline">
                {action.name === 'CANCEL' ? 'Keep incident' : 'Cancel'}
              </Button>
            </DialogClose>
            <Button type="submit" disabled={change.isPending}>
              {change.isPending ? 'Saving…' : label}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}

/** Where 009 and 010 put the model and the conversation. Manual controls never depend on it. */
function InvestigationArea({ incident }: { incident: Incident }) {
  const text =
    incident.status === 'OPEN'
      ? 'The investigation has not started.'
      : incident.status === 'INVESTIGATING'
        ? 'AI-assisted investigation is not available yet. Use the actions above to record progress.'
        : incident.status === 'CANCELLED'
          ? 'The incident was cancelled. No conversation was recorded for it.'
          : 'No conversation was recorded for this incident.'
  return (
    <section aria-labelledby="workspace-heading" className="flex min-w-0 flex-col gap-2 rounded-lg border bg-white p-4">
      <h3 id="workspace-heading" className="font-semibold">
        Investigation
      </h3>
      <p className="text-sm text-muted-foreground">{text}</p>
    </section>
  )
}

function ReportedDetails({ incident }: { incident: Incident }) {
  const rows: [string, string][] = [
    ['Investigator', userLabel(incident.investigator)],
    ['Reported by', userLabel(incident.createdBy)],
    ['Reported at', formatDateTime(incident.createdAt)],
    ['Started at', formatDateTime(incident.occurredAt)],
    ['Affected services', incident.affectedServices.length > 0 ? incident.affectedServices.join(', ') : 'Unknown'],
    ['Description', incident.description],
    ['Symptoms', incident.symptoms ?? 'None given'],
    ['Additional context', incident.additionalContext ?? 'None given'],
  ]
  return (
    <section aria-labelledby="details-heading" className="flex min-w-0 flex-col gap-3 rounded-lg border bg-white p-4">
      <h3 id="details-heading" className="font-semibold">
        Details
      </h3>
      <dl className="flex min-w-0 flex-col gap-2 text-sm">
        {rows.map(([term, value]) => (
          <div key={term} className="min-w-0">
            <dt className="text-muted-foreground">{term}</dt>
            <dd className="whitespace-pre-wrap [overflow-wrap:anywhere]">{value}</dd>
          </div>
        ))}
      </dl>
    </section>
  )
}

/** Incident events only, oldest first. Conversations and evidence are kept apart. */
function Timeline({ projectId, incidentId }: { projectId: string; incidentId: string }) {
  const session = useSession()
  const user = useCurrentUser()
  const [page, setPage] = useState(0)
  const timeline = useQuery({
    queryKey: incidentKeys.timeline(user.id, projectId, incidentId, page),
    queryFn: ({ signal }) => fetchTimeline(session, projectId, incidentId, page, TIMELINE_PAGE_SIZE, signal),
  })

  return (
    <section aria-labelledby="timeline-heading" className="flex min-w-0 flex-col gap-3 rounded-lg border bg-white p-4">
      <h3 id="timeline-heading" className="font-semibold">
        Timeline
      </h3>
      {timeline.status === 'pending' && <LoadingState label="Loading timeline…" />}
      {timeline.status === 'error' && (
        <ErrorState
          error={toRequestError(timeline.error)}
          onRetry={toRequestError(timeline.error).isRetryable ? () => void timeline.refetch() : undefined}
        />
      )}
      {timeline.status === 'success' && (
        <>
          <ol aria-label="Incident timeline" className="flex flex-col gap-3">
            {timeline.data.content.map((event) => (
              <li key={event.id} className="min-w-0 border-l-2 border-slate-200 pl-3 text-sm">
                <p className="font-medium">{describeEvent(event)}</p>
                <p className="text-muted-foreground">
                  {userLabel(event.actor)} · <time dateTime={event.createdAt}>{formatDateTime(event.createdAt)}</time>
                </p>
                {event.reason && <p className="whitespace-pre-wrap [overflow-wrap:anywhere]">Reason: {event.reason}</p>}
              </li>
            ))}
          </ol>
          {timeline.data.totalPages > 1 && (
            <PaginationControls page={page} totalPages={timeline.data.totalPages} onPageChange={setPage} />
          )}
        </>
      )}
    </section>
  )
}
