import { useMutation, useQueryClient } from '@tanstack/react-query'
import { Link, useNavigate, useParams } from 'react-router'
import { toast } from 'sonner'
import { toRequestError } from '@/api/request-error'
import { EmptyState, ErrorState, LoadingState } from '@/components/states'
import { Button } from '@/components/ui/button'
import { AccessDenied, RequirePermission } from '@/features/access/access-denied'
import { useRefreshGrants } from '@/features/access/use-access'
import { useProject } from '@/features/projects/use-projects'
import { useCurrentUser, useSession } from '@/features/session/session-context'
import { logDebug } from '@/lib/logger'
import { createIncident, incidentKeys, type IncidentDraft } from './incident-api'
import { emptyDraft, IncidentForm } from './incident-form'

export function NewIncidentPage() {
  const projectId = useParams().projectId!
  return (
    <RequirePermission permission="CREATE_INCIDENT" projectId={projectId}>
      <NewIncident projectId={projectId} />
    </RequirePermission>
  )
}

/** Reports an incident, then opens it. The reporter becomes its investigator. */
function NewIncident({ projectId }: { projectId: string }) {
  const session = useSession()
  const user = useCurrentUser()
  const queryClient = useQueryClient()
  const navigate = useNavigate()
  const refreshGrants = useRefreshGrants()
  const project = useProject(projectId)
  const create = useMutation({
    mutationFn: (draft: IncidentDraft) => createIncident(session, projectId, draft),
    retry: false,
    onSuccess: async (incident) => {
      toast.success(`${incident.incidentNumber} was reported`)
      await queryClient.invalidateQueries({ queryKey: incidentKeys.lists(user.id, projectId) })
      await navigate(`/projects/${projectId}/incidents/${incident.id}`, { replace: true })
    },
    onError: (error) => {
      if (toRequestError(error).kind === 'forbidden') void refreshGrants()
    },
  })

  if (project.status === 'pending') return <LoadingState label="Loading project…" />
  if (project.status === 'error') {
    const error = toRequestError(project.error)
    if (error.kind === 'forbidden') return <AccessDenied />
    return <ErrorState error={error} onRetry={error.isRetryable ? () => void project.refetch() : undefined} />
  }
  if (project.data.status !== 'ACTIVE') {
    return (
      <EmptyState title="New incidents are off for this project">
        {project.data.name} is disabled. Incidents can be reported again once an admin reactivates it.
      </EmptyState>
    )
  }

  const failure = create.error ? toRequestError(create.error) : null
  return (
    <div className="flex max-w-2xl min-w-0 flex-col gap-4">
      <div>
        <h2 className="text-xl font-semibold">New Incident</h2>
        <p className="text-sm text-muted-foreground">
          Report what you know now. You can correct the details while the incident is open or under investigation.
        </p>
      </div>
      <div className="rounded-lg border bg-white p-4">
        <IncidentForm
          initial={emptyDraft}
          serverError={failure && <ServerError message={failure.message} requestId={failure.requestId} />}
          onSubmit={(draft) => {
            logDebug('user.action', { action: 'report-incident', projectId })
            create.mutate(draft)
          }}
          actions={
            <div className="flex flex-wrap gap-2">
              <Button type="submit" disabled={create.isPending}>
                {create.isPending ? 'Reporting…' : 'Report incident'}
              </Button>
              <Button asChild variant="outline">
                <Link to={`/projects/${projectId}/incidents`}>Cancel</Link>
              </Button>
            </div>
          }
        />
      </div>
    </div>
  )
}

export function ServerError({ message, requestId }: { message: string; requestId?: string }) {
  return (
    <>
      <p>{message}</p>
      {requestId && (
        <p className="text-xs">
          Request ID: <span className="font-mono">{requestId}</span>
        </p>
      )}
    </>
  )
}
