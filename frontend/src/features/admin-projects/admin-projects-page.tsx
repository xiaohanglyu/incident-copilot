import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Plus } from 'lucide-react'
import { useState, type FormEvent } from 'react'
import { Link, useSearchParams } from 'react-router'
import { toast } from 'sonner'
import { DEFAULT_PAGE_SIZE } from '@/api/pagination'
import { listQueryOptions } from '@/api/queries'
import { toRequestError } from '@/api/request-error'
import { PaginationControls } from '@/components/pagination-controls'
import { EmptyState, ErrorState, LoadingState } from '@/components/states'
import { Button } from '@/components/ui/button'
import { Dialog, DialogClose, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle, DialogTrigger } from '@/components/ui/dialog'
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from '@/components/ui/table'
import { AccessDenied, RequirePermission } from '@/features/access/access-denied'
import { describeError, errorCode } from '@/features/access/error-messages'
import { useRefreshGrants } from '@/features/access/use-access'
import { adminProjectKeys, decodeProject, projectKeys, projectList, projectPath, type Project, type ProjectDetails } from '@/features/projects/project-api'
import { ProjectDetailsFields, validateDetails, type DetailsErrors } from '@/features/projects/project-details-form'
import { EditProjectButton, ProjectStatusBadge } from '@/features/projects/project-overview-page'
import { useCurrentUser, useSession } from '@/features/session/session-context'
import { formatTime } from '@/features/users/user-api'
import { logDebug } from '@/lib/logger'
import { OwnerPicker, type Owner } from './owner-picker'

/** The same projects as the user's own list, cached apart for this page. */
const adminProjectList = (me: string) => ({ ...projectList(me), key: adminProjectKeys.all(me) })

export function AdminProjectsPage() {
  return (
    <RequirePermission permission="MANAGE_PROJECTS">
      <AdminProjects />
    </RequirePermission>
  )
}

function useRefreshProjectLists() {
  const queryClient = useQueryClient()
  const me = useCurrentUser()
  return () =>
    Promise.all([
      queryClient.invalidateQueries({ queryKey: adminProjectKeys.all(me.id) }),
      queryClient.invalidateQueries({ queryKey: projectKeys.lists(me.id) }),
    ])
}

function AdminProjects() {
  const session = useSession()
  const me = useCurrentUser()
  const [searchParams, setSearchParams] = useSearchParams()
  const page = Math.max(Number.parseInt(searchParams.get('page') ?? '0', 10) || 0, 0)
  const projects = useQuery({
    ...listQueryOptions(session, adminProjectList(me.id), { page, size: DEFAULT_PAGE_SIZE }),
  })

  if (projects.status === 'error' && toRequestError(projects.error).kind === 'forbidden') return <AccessDenied />

  return (
    <div className="flex min-w-0 flex-col gap-4">
      <div>
        <CreateProjectButton />
      </div>
      {projects.status === 'pending' && <LoadingState label="Loading projects…" />}
      {projects.status === 'error' && (
        <ErrorState
          error={toRequestError(projects.error)}
          onRetry={toRequestError(projects.error).isRetryable ? () => void projects.refetch() : undefined}
        />
      )}
      {projects.status === 'success' && projects.data.content.length === 0 && (
        <EmptyState title="No projects yet">Create the first project and choose its owners.</EmptyState>
      )}
      {projects.status === 'success' && projects.data.content.length > 0 && (
        <>
          <Table aria-label="Projects">
            <TableHeader>
              <TableRow>
                <TableHead>Name</TableHead>
                <TableHead>Status</TableHead>
                <TableHead>Description</TableHead>
                <TableHead>Created</TableHead>
                <TableHead>
                  <span className="sr-only">Actions</span>
                </TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {projects.data.content.map((project) => (
                <TableRow key={project.id}>
                  <TableCell>
                    <Link className="font-medium text-primary underline-offset-4 hover:underline" to={`/projects/${project.id}`}>
                      {project.name}
                    </Link>
                  </TableCell>
                  <TableCell>
                    <ProjectStatusBadge project={project} />
                  </TableCell>
                  <TableCell className="max-w-80 truncate">{project.description ?? '—'}</TableCell>
                  <TableCell>{formatTime(project.createdAt)}</TableCell>
                  <TableCell>
                    <div className="flex gap-2">
                      <EditProjectButton project={project} label="Edit" />
                      <ProjectStatusButton project={project} />
                    </div>
                  </TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
          <PaginationControls
            page={page}
            totalPages={projects.data.totalPages}
            onPageChange={(next) => setSearchParams(next === 0 ? {} : { page: String(next) })}
          />
        </>
      )}
    </div>
  )
}

function CreateProjectButton() {
  const session = useSession()
  const refreshLists = useRefreshProjectLists()
  const refreshGrants = useRefreshGrants()
  const [isOpen, setOpen] = useState(false)
  const [details, setDetails] = useState<ProjectDetails>({ name: '', description: '' })
  const [owners, setOwners] = useState<Owner[]>([])
  const [errors, setErrors] = useState<DetailsErrors & { owners?: string }>({})
  const create = useMutation({
    mutationFn: () =>
      session.request('/api/v1/projects', {
        method: 'POST',
        body: {
          name: details.name.trim(),
          description: details.description.trim() || null,
          ownerIds: owners.map((owner) => owner.id),
        },
        decode: decodeProject,
      }),
    retry: false,
    onSuccess: async (project) => {
      toast.success(`Created ${project.name}`)
      close()
      await refreshLists()
    },
    onError: (error) => {
      if (toRequestError(error).kind === 'forbidden') void refreshGrants()
    },
  })

  function close() {
    setOpen(false)
    setDetails({ name: '', description: '' })
    setOwners([])
    setErrors({})
    create.reset()
  }

  function submit(event: FormEvent) {
    event.preventDefault()
    const found: DetailsErrors & { owners?: string } = validateDetails(details)
    if (owners.length === 0) found.owners = 'Choose at least one active owner.'
    setErrors(found)

    if (found.name || found.owners) return

    logDebug('user.action', { action: 'create-project' })
    create.mutate()
  }

  const code = errorCode(create.error)
  const nameError = errors.name ?? (code === 'PROJECT_NAME_ALREADY_EXISTS' ? describeError(create.error) : undefined)
  return (
    <Dialog open={isOpen} onOpenChange={(open) => (open ? setOpen(true) : close())}>
      <DialogTrigger asChild>
        <Button>
          <Plus aria-hidden="true" />
          Create project
        </Button>
      </DialogTrigger>
      <DialogContent>
        <DialogHeader>
          <DialogTitle>Create a project</DialogTitle>
          <DialogDescription>Owners manage the project's details and members.</DialogDescription>
        </DialogHeader>
        <form noValidate onSubmit={submit} className="flex flex-col gap-4">
          <ProjectDetailsFields details={details} errors={{ name: nameError }} onChange={setDetails} />
          <OwnerPicker owners={owners} onChange={setOwners} error={errors.owners} />
          {create.isError && code !== 'PROJECT_NAME_ALREADY_EXISTS' && (
            <p role="alert" className="text-sm text-destructive [overflow-wrap:anywhere]">
              {describeError(create.error)}
            </p>
          )}
          <DialogFooter>
            <DialogClose asChild>
              <Button variant="outline">Cancel</Button>
            </DialogClose>
            <Button type="submit" disabled={create.isPending}>
              Create
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}

function ProjectStatusButton({ project }: { project: Project }) {
  const session = useSession()
  const refreshLists = useRefreshProjectLists()
  const queryClient = useQueryClient()
  const me = useCurrentUser()
  const [isOpen, setOpen] = useState(false)
  const next = project.status === 'ACTIVE' ? 'DISABLED' : 'ACTIVE'
  const verb = next === 'DISABLED' ? 'Disable' : 'Reactivate'
  const change = useMutation({
    mutationFn: () => session.request(`${projectPath(project.id)}/status`, { method: 'PATCH', body: { status: next } }),
    retry: false,
    onSuccess: async () => {
      setOpen(false)
      toast.success(next === 'DISABLED' ? `${project.name} is disabled` : `${project.name} is active again`)
      await Promise.all([refreshLists(), queryClient.invalidateQueries({ queryKey: projectKeys.project(me.id, project.id) })])
    },
  })

  function submit() {
    logDebug('user.action', { action: 'change-project-status', projectId: project.id, toStatus: next })
    change.mutate()
  }

  return (
    <Dialog
      open={isOpen}
      onOpenChange={(open) => {
        setOpen(open)
        if (!open) change.reset()
      }}
    >
      <DialogTrigger asChild>
        <Button variant="outline" size="sm" aria-label={`${verb} ${project.name}`}>
          {verb}
        </Button>
      </DialogTrigger>
      <DialogContent>
        <DialogHeader>
          <DialogTitle>
            {verb} {project.name}?
          </DialogTitle>
          <DialogDescription>
            {next === 'DISABLED'
              ? 'Members lose access until an admin reactivates it. Admins can still open and maintain it.'
              : 'Members get their access back. The project needs an active owner.'}
          </DialogDescription>
        </DialogHeader>
        {change.isError && (
          <p role="alert" className="text-sm text-destructive [overflow-wrap:anywhere]">
            {describeError(change.error)}
          </p>
        )}
        <DialogFooter>
          <DialogClose asChild>
            <Button variant="outline">Cancel</Button>
          </DialogClose>
          <Button variant={next === 'DISABLED' ? 'destructive' : 'default'} disabled={change.isPending} onClick={submit}>
            {verb}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  )
}
