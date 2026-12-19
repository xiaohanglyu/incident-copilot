import { Cpu, FolderKanban, ShieldCheck, Users } from 'lucide-react'
import { Link } from 'react-router'
import { toRequestError } from '@/api/request-error'
import { EmptyState, ErrorState, LoadingState } from '@/components/states'
import { hasAnyGrant } from '@/features/access/grants'
import { useAccess } from '@/features/access/use-access'
import { useActiveProjects } from '@/features/projects/use-projects'
import { SignOutButton } from '@/features/session/account-panel'
import { CopyButton } from '@/features/session/copy-button'
import { accountLabel } from '@/features/session/profile'
import { useCurrentUser } from '@/features/session/session-context'

export function HomePage() {
  const user = useCurrentUser()
  const access = useAccess()

  return (
    <div className="flex max-w-3xl flex-col gap-6">
      <section className="flex flex-col gap-2">
        <h2 className="text-2xl font-semibold [overflow-wrap:anywhere]">Welcome, {accountLabel(user)}</h2>
        {user.email && <p className="text-muted-foreground [overflow-wrap:anywhere]">{user.email}</p>}
        <div className="flex flex-wrap items-center gap-1 text-sm">
          <span className="text-muted-foreground">Your user ID:</span>
          <span className="font-mono [overflow-wrap:anywhere]" data-testid="own-user-id">
            {user.id}
          </span>
          <CopyButton value={user.id} label="Copy your user ID" />
        </div>
      </section>

      {access.status === 'loading' && <LoadingState label="Loading your access…" />}
      {access.status === 'error' && (
        <ErrorState title="We couldn't load your access" error={access.error} onRetry={access.retry} />
      )}
      {access.status === 'ready' && !hasAnyGrant(access.grants) && <NoAccess />}
      {access.status === 'ready' && hasAnyGrant(access.grants) && (
        <>
          <YourProjects />
          {(access.can('MANAGE_USERS_AND_ROLES') || access.can('MANAGE_PROJECTS') || access.can('MANAGE_MODEL_CONFIGURATION')) && (
            <section className="flex flex-col gap-3">
              <h3 className="flex items-center gap-2 font-semibold">
                <ShieldCheck aria-hidden="true" className="size-4" />
                Administration
              </h3>
              <div className="flex flex-wrap gap-2">
                {access.can('MANAGE_USERS_AND_ROLES') && <HomeLink to="/admin/users" icon={Users} label="Manage users" />}
                {access.can('MANAGE_PROJECTS') && <HomeLink to="/admin/projects" icon={FolderKanban} label="Manage projects" />}
                {access.can('MANAGE_MODEL_CONFIGURATION') && <HomeLink to="/admin/models" icon={Cpu} label="Model Registry" />}
              </div>
            </section>
          )}
        </>
      )}
    </div>
  )
}

function NoAccess() {
  return (
    <section className="flex flex-col items-start gap-3 rounded-lg border bg-white p-6">
      <h3 className="text-lg font-semibold">You don't have access to any projects yet</h3>
      <p className="text-muted-foreground">
        Your account is ready. Send your user ID to an admin or a project owner so they can add you to a project.
      </p>
      <SignOutButton />
    </section>
  )
}

function YourProjects() {
  const projects = useActiveProjects()
  return (
    <section className="flex flex-col gap-3">
      <h3 className="font-semibold">Your projects</h3>
      {projects.status === 'pending' && <LoadingState label="Loading projects…" />}
      {projects.status === 'error' && (
        <ErrorState
          error={toRequestError(projects.error)}
          onRetry={toRequestError(projects.error).isRetryable ? () => void projects.refetch() : undefined}
        />
      )}
      {projects.status === 'success' && projects.data.length === 0 && (
        <EmptyState title="No active projects">Projects you belong to appear here.</EmptyState>
      )}
      {projects.status === 'success' && projects.data.length > 0 && (
        <ul className="grid gap-2 sm:grid-cols-2">
          {projects.data.map((project) => (
            <li key={project.id}>
              <Link
                to={`/projects/${project.id}`}
                className="flex flex-col rounded-lg border bg-white p-4 outline-none hover:border-indigo-400 focus-visible:ring-2 focus-visible:ring-ring"
              >
                <span className="font-medium [overflow-wrap:anywhere]">{project.name}</span>
                {project.description && (
                  <span className="text-sm text-muted-foreground [overflow-wrap:anywhere]">{project.description}</span>
                )}
              </Link>
            </li>
          ))}
        </ul>
      )}
    </section>
  )
}

function HomeLink({ to, icon: Icon, label }: { to: string; icon: typeof Users; label: string }) {
  return (
    <Link
      to={to}
      className="inline-flex min-h-10 items-center gap-2 rounded-md border bg-white px-4 text-sm font-medium outline-none hover:bg-muted focus-visible:ring-2 focus-visible:ring-ring"
    >
      <Icon aria-hidden="true" className="size-4" />
      {label}
    </Link>
  )
}
