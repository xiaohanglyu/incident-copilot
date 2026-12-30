import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { Link, useParams } from 'react-router'
import { toast } from 'sonner'
import { toRequestError } from '@/api/request-error'
import { ErrorState, LoadingState } from '@/components/states'
import { StatusBadge } from '@/components/status-badge'
import { Button } from '@/components/ui/button'
import { Checkbox } from '@/components/ui/checkbox'
import { Dialog, DialogClose, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle, DialogTrigger } from '@/components/ui/dialog'
import { AccessDenied, RequirePermission } from '@/features/access/access-denied'
import { describeError } from '@/features/access/error-messages'
import { useRefreshGrants } from '@/features/access/use-access'
import { CopyButton } from '@/features/session/copy-button'
import { personLabel } from '@/features/session/profile'
import { useCurrentUser, useSession } from '@/features/session/session-context'
import { logDebug } from '@/lib/logger'
import { changeUserStatus, fetchUser, formatTime, replaceGlobalRoles, userKeys, type UserDetail } from './user-api'

export function UserDetailPage() {
  return (
    <RequirePermission permission="MANAGE_USERS_AND_ROLES">
      <UserDetailView userId={useParams().userId!} />
    </RequirePermission>
  )
}

function UserDetailView({ userId }: { userId: string }) {
  const session = useSession()
  const me = useCurrentUser()
  const user = useQuery({
    queryKey: userKeys.detail(me.id, userId),
    queryFn: ({ signal }) => fetchUser(session, userId, signal),
  })

  if (user.status === 'pending') return <LoadingState label="Loading user…" />
  if (user.status === 'error') {
    const error = toRequestError(user.error)
    if (error.kind === 'forbidden') return <AccessDenied />
    if (error.status === 404) return <ErrorState title="User not found" error={error} />
    return <ErrorState error={error} onRetry={error.isRetryable ? () => void user.refetch() : undefined} />
  }

  const detail = user.data
  const isSelf = detail.id === me.id
  return (
    <div className="flex max-w-3xl flex-col gap-6">
      <Link to="/admin/users" className="text-sm text-primary underline-offset-4 hover:underline">
        Back to users
      </Link>
      <section className="flex flex-col gap-3 rounded-lg border bg-white p-4">
        <div className="flex flex-wrap items-center gap-3">
          <h2 className="min-w-0 text-xl font-semibold [overflow-wrap:anywhere]">{personLabel(detail, detail.id)}</h2>
          {detail.status === 'ACTIVE' ? (
            <StatusBadge tone="success">Active</StatusBadge>
          ) : (
            <StatusBadge tone="neutral">Disabled</StatusBadge>
          )}
        </div>
        <dl className="grid gap-x-6 gap-y-2 text-sm sm:grid-cols-[auto_1fr]">
          <dt className="text-muted-foreground">User ID</dt>
          <dd className="flex items-center gap-1 font-mono [overflow-wrap:anywhere]">
            {detail.id}
            <CopyButton value={detail.id} label="Copy user ID" />
          </dd>
          <dt className="text-muted-foreground">Email</dt>
          <dd className="[overflow-wrap:anywhere]">{detail.email ?? '—'}</dd>
          <dt className="text-muted-foreground">Last sign-in</dt>
          <dd>{formatTime(detail.lastLoginAt)}</dd>
          <dt className="text-muted-foreground">Created</dt>
          <dd>{formatTime(detail.createdAt)}</dd>
          {detail.disabledAt && (
            <>
              <dt className="text-muted-foreground">Disabled</dt>
              <dd>{formatTime(detail.disabledAt)}</dd>
            </>
          )}
        </dl>
      </section>
      {isSelf ? (
        <p className="rounded-lg border bg-white p-4 text-sm text-muted-foreground">
          You cannot change your own roles or status. Ask another admin.
        </p>
      ) : (
        <>
          <GlobalRolesForm key={detail.globalRoles.join()} user={detail} />
          <StatusControl user={detail} />
        </>
      )}
    </div>
  )
}

function useUserChange<T>(change: (value: T) => Promise<void>, success: string, onDone?: () => void) {
  const queryClient = useQueryClient()
  const me = useCurrentUser()
  const refreshGrants = useRefreshGrants()
  return useMutation({
    mutationFn: change,
    retry: false,
    onSuccess: async () => {
      onDone?.()
      toast.success(success)
      await queryClient.invalidateQueries({ queryKey: userKeys.all(me.id) })
    },
    onError: (error) => {
      if (toRequestError(error).kind === 'forbidden') void refreshGrants()
    },
  })
}

function GlobalRolesForm({ user }: { user: UserDetail }) {
  const session = useSession()
  const [isAdmin, setAdmin] = useState(user.globalRoles.includes('ADMIN'))
  const save = useUserChange(
    (roles: string[]) => replaceGlobalRoles(session, user.id, roles),
    'Global roles saved',
  )
  const isChanged = isAdmin !== user.globalRoles.includes('ADMIN')

  function submit() {
    logDebug('user.action', { action: 'change-global-roles', userId: user.id })
    save.mutate(isAdmin ? ['ADMIN'] : [])
  }

  return (
    <section className="flex flex-col gap-3 rounded-lg border bg-white p-4">
      <h3 className="font-semibold">Global roles</h3>
      <label className="flex items-start gap-3">
        <Checkbox className="mt-0.5" checked={isAdmin} onChange={(event) => setAdmin(event.target.checked)} />
        <span className="flex flex-col">
          <span className="text-sm font-medium">Admin</span>
          <span className="text-xs text-muted-foreground">Manages users, roles and every project</span>
        </span>
      </label>
      {save.isError && (
        <p role="alert" className="text-sm text-destructive [overflow-wrap:anywhere]">
          {describeError(save.error)}
        </p>
      )}
      <Button className="self-start" disabled={!isChanged || save.isPending} onClick={submit}>
        Save roles
      </Button>
    </section>
  )
}

function StatusControl({ user }: { user: UserDetail }) {
  const session = useSession()
  const [isOpen, setOpen] = useState(false)
  const next = user.status === 'ACTIVE' ? 'DISABLED' : 'ACTIVE'
  const verb = next === 'DISABLED' ? 'Disable' : 'Enable'
  const change = useUserChange(
    () => changeUserStatus(session, user.id, next),
    next === 'DISABLED' ? 'Account disabled' : 'Account enabled',
    () => setOpen(false),
  )

  function submit() {
    logDebug('user.action', { action: 'change-user-status', userId: user.id, toStatus: next })
    change.mutate(undefined)
  }

  return (
    <section className="flex flex-col items-start gap-3 rounded-lg border bg-white p-4">
      <h3 className="font-semibold">Account status</h3>
      <p className="text-sm text-muted-foreground">
        {next === 'DISABLED'
          ? 'Disabling ends all of their sessions. They cannot sign in until enabled again.'
          : 'Enabling lets them sign in again with their existing roles.'}
      </p>
      <Dialog
        open={isOpen}
        onOpenChange={(open) => {
          setOpen(open)
          if (!open) change.reset()
        }}
      >
        <DialogTrigger asChild>
          <Button variant={next === 'DISABLED' ? 'destructive' : 'default'}>{verb} account</Button>
        </DialogTrigger>
        <DialogContent>
          <DialogHeader>
            <DialogTitle>{verb} this account?</DialogTitle>
            <DialogDescription className="[overflow-wrap:anywhere]">{personLabel(user, user.id)}</DialogDescription>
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
            <Button
              variant={next === 'DISABLED' ? 'destructive' : 'default'}
              disabled={change.isPending}
              onClick={submit}
            >
              {verb}
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>
    </section>
  )
}
