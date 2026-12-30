import { useMutation, useQueryClient } from '@tanstack/react-query'
import { Pencil, Users } from 'lucide-react'
import { useState } from 'react'
import { Link, useParams } from 'react-router'
import { toast } from 'sonner'
import { toRequestError } from '@/api/request-error'
import { ErrorState, LoadingState } from '@/components/states'
import { StatusBadge } from '@/components/status-badge'
import { Button } from '@/components/ui/button'
import { Dialog, DialogClose, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle, DialogTrigger } from '@/components/ui/dialog'
import { AccessDenied } from '@/features/access/access-denied'
import { describeError, errorCode } from '@/features/access/error-messages'
import { useAccess, useRefreshGrants } from '@/features/access/use-access'
import { useCurrentUser, useSession } from '@/features/session/session-context'
import { logDebug } from '@/lib/logger'
import { adminProjectKeys, projectKeys, updateProject, type Project, type ProjectDetails } from './project-api'
import { ProjectDetailsForm } from './project-details-form'
import { useProject } from './use-projects'

export function ProjectOverviewPage() {
  const projectId = useParams().projectId!
  const project = useProject(projectId)
  const access = useAccess()

  if (project.status === 'pending') return <LoadingState label="Loading project…" />
  if (project.status === 'error') {
    const error = toRequestError(project.error)
    if (error.kind === 'forbidden') return <AccessDenied />
    if (error.status === 404) return <ErrorState title="Project not found" error={error} />
    return <ErrorState error={error} onRetry={error.isRetryable ? () => void project.refetch() : undefined} />
  }

  const canEdit = access.can('MANAGE_PROJECT_METADATA', projectId)
  const canManageMembers = access.can('MANAGE_PROJECT_MEMBERS', projectId)
  return (
    <section className="flex max-w-3xl flex-col gap-4">
      <div className="flex flex-wrap items-center gap-3">
        <h2 className="min-w-0 text-2xl font-semibold [overflow-wrap:anywhere]">{project.data.name}</h2>
        <ProjectStatusBadge project={project.data} />
      </div>
      <p className="text-muted-foreground [overflow-wrap:anywhere]">{project.data.description ?? 'No description yet.'}</p>
      <div className="flex flex-wrap gap-2">
        {canEdit && <EditProjectButton project={project.data} />}
        {canManageMembers && (
          <Button asChild variant="outline">
            <Link to={`/projects/${projectId}/members`}>
              <Users aria-hidden="true" />
              Manage members
            </Link>
          </Button>
        )}
      </div>
    </section>
  )
}

export function ProjectStatusBadge({ project }: { project: Pick<Project, 'status'> }) {
  return project.status === 'ACTIVE' ? (
    <StatusBadge tone="success">Active</StatusBadge>
  ) : (
    <StatusBadge tone="neutral">Disabled</StatusBadge>
  )
}

/** Edits name and description. Owners of active projects and admins can. */
export function EditProjectButton({ project, label = 'Edit details' }: { project: Project; label?: string }) {
  const [isOpen, setOpen] = useState(false)
  const session = useSession()
  const user = useCurrentUser()
  const queryClient = useQueryClient()
  const refreshGrants = useRefreshGrants()
  const save = useMutation({
    mutationFn: (details: ProjectDetails) => updateProject(session, project.id, details),
    retry: false,
    onSuccess: async () => {
      setOpen(false)
      toast.success('Project details saved')
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: projectKeys.project(user.id, project.id) }),
        queryClient.invalidateQueries({ queryKey: projectKeys.lists(user.id) }),
        queryClient.invalidateQueries({ queryKey: adminProjectKeys.all(user.id) }),
      ])
    },
    onError: (error) => {
      if (toRequestError(error).kind === 'forbidden') void refreshGrants()
    },
  })

  const isNameTaken = errorCode(save.error) === 'PROJECT_NAME_ALREADY_EXISTS'
  return (
    <Dialog
      open={isOpen}
      onOpenChange={(open) => {
        setOpen(open)
        save.reset()
      }}
    >
      <DialogTrigger asChild>
        <Button variant="outline">
          <Pencil aria-hidden="true" />
          {label}
        </Button>
      </DialogTrigger>
      <DialogContent>
        <DialogHeader>
          <DialogTitle>Edit project details</DialogTitle>
          <DialogDescription>Members see the new name and description at once.</DialogDescription>
        </DialogHeader>
        <ProjectDetailsForm
          initial={{ name: project.name, description: project.description ?? '' }}
          nameError={isNameTaken ? describeError(save.error) : undefined}
          serverError={save.isError && !isNameTaken ? describeError(save.error) : undefined}
          onSubmit={(details) => {
            logDebug('user.action', { action: 'edit-project', projectId: project.id })
            save.mutate(details)
          }}
          actions={
            <DialogFooter>
              <DialogClose asChild>
                <Button variant="outline">Cancel</Button>
              </DialogClose>
              <Button type="submit" disabled={save.isPending}>
                Save
              </Button>
            </DialogFooter>
          }
        />
      </DialogContent>
    </Dialog>
  )
}
