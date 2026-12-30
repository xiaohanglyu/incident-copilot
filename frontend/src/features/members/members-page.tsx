import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useRef, useState } from 'react'
import { useParams, useSearchParams } from 'react-router'
import { toast } from 'sonner'
import { DEFAULT_PAGE_SIZE } from '@/api/pagination'
import { listQueryOptions } from '@/api/queries'
import { toRequestError } from '@/api/request-error'
import { PaginationControls } from '@/components/pagination-controls'
import { EmptyState, ErrorState, LoadingState } from '@/components/states'
import { StatusBadge } from '@/components/status-badge'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from '@/components/ui/table'
import { AccessDenied, RequirePermission } from '@/features/access/access-denied'
import { roleLabel, type ProjectRole } from '@/features/access/roles'
import { useRefreshGrants } from '@/features/access/use-access'
import { personLabel } from '@/features/session/profile'
import { useCurrentUser, useSession } from '@/features/session/session-context'
import { logDebug } from '@/lib/logger'
import { AddMemberForm } from './add-member-form'
import { addMember, memberKeys, memberList, type Member, type MemberIdentifier } from './member-api'
import { MemberRolesDialog, RemoveMemberDialog } from './member-dialogs'

export function MembersPage() {
  const projectId = useParams().projectId!
  return (
    <RequirePermission permission="MANAGE_PROJECT_MEMBERS" projectId={projectId}>
      <Members projectId={projectId} />
    </RequirePermission>
  )
}

type OpenDialog = { kind: 'roles' | 'remove'; member: Member }

function Members({ projectId }: { projectId: string }) {
  const session = useSession()
  const user = useCurrentUser()
  const queryClient = useQueryClient()
  const refreshGrants = useRefreshGrants()
  const [searchParams, setSearchParams] = useSearchParams()
  const page = Math.max(Number.parseInt(searchParams.get('page') ?? '0', 10) || 0, 0)
  const [dialog, setDialog] = useState<OpenDialog | null>(null)
  const listHeading = useRef<HTMLHeadingElement>(null)
  const members = useQuery({
    ...listQueryOptions(session, memberList(user.id, projectId), { page, size: DEFAULT_PAGE_SIZE }),
  })

  async function add(identifier: MemberIdentifier, roles: ProjectRole[]) {
    logDebug('user.action', { action: 'add-member', projectId })

    try {
      const member = await addMember(session, projectId, identifier, roles)
      toast.success(`${personLabel(member, member.userId)} was added`)
      await queryClient.invalidateQueries({ queryKey: memberKeys.lists(user.id, projectId) })
      return member
    } catch (error) {
      if (toRequestError(error).kind === 'forbidden') void refreshGrants()
      throw error
    }
  }

  function editExisting(identifier: MemberIdentifier) {
    const loaded = members.data?.content ?? []
    const member = loaded.find((candidate) =>
      'userId' in identifier
        ? candidate.userId === identifier.userId
        : candidate.email?.toLowerCase() === identifier.email.toLowerCase(),
    )
    if (member) setDialog({ kind: 'roles', member })
    else listHeading.current?.focus()
  }

  if (members.status === 'error' && toRequestError(members.error).kind === 'forbidden') {
    return <AccessDenied />
  }

  return (
    <div className="flex min-w-0 flex-col gap-6">
      <section className="flex min-w-0 flex-col gap-3">
        <h2 ref={listHeading} tabIndex={-1} className="text-xl font-semibold outline-none">
          Members
        </h2>
        {members.status === 'pending' && <LoadingState label="Loading members…" />}
        {members.status === 'error' && (
          <ErrorState
            error={toRequestError(members.error)}
            onRetry={toRequestError(members.error).isRetryable ? () => void members.refetch() : undefined}
          />
        )}
        {members.status === 'success' && members.data.content.length === 0 && (
          <EmptyState title="No members on this page" />
        )}
        {members.status === 'success' && members.data.content.length > 0 && (
          <>
            <Table aria-label="Members">
              <TableHeader>
                <TableRow>
                  <TableHead>Name</TableHead>
                  <TableHead>Status</TableHead>
                  <TableHead>Roles</TableHead>
                  <TableHead>
                    <span className="sr-only">Actions</span>
                  </TableHead>
                </TableRow>
              </TableHeader>
              <TableBody>
                {members.data.content.map((member) => (
                  <MemberRow
                    key={member.userId}
                    member={member}
                    isSelf={member.userId === user.id}
                    onEdit={() => setDialog({ kind: 'roles', member })}
                    onRemove={() => setDialog({ kind: 'remove', member })}
                  />
                ))}
              </TableBody>
            </Table>
            <PaginationControls
              page={page}
              totalPages={members.data.totalPages}
              onPageChange={(next) => setSearchParams(next === 0 ? {} : { page: String(next) })}
            />
          </>
        )}
      </section>

      <AddMemberForm onAdd={add} onEditExisting={editExisting} />

      {dialog?.kind === 'roles' && (
        <MemberRolesDialog
          key={dialog.member.userId}
          projectId={projectId}
          member={dialog.member}
          open
          onOpenChange={(open) => !open && setDialog(null)}
        />
      )}
      {dialog?.kind === 'remove' && (
        <RemoveMemberDialog
          projectId={projectId}
          member={dialog.member}
          open
          onOpenChange={(open) => !open && setDialog(null)}
        />
      )}
    </div>
  )
}

function MemberRow({
  member,
  isSelf,
  onEdit,
  onRemove,
}: {
  member: Member
  isSelf: boolean
  onEdit: () => void
  onRemove: () => void
}) {
  const name = personLabel(member, member.userId)
  return (
    <TableRow>
      <TableCell>
        <div className="flex flex-col">
          <span className="font-medium">{name}</span>
          {member.email && member.email !== name && <span className="text-xs text-muted-foreground">{member.email}</span>}
          <span className="font-mono text-xs text-muted-foreground">{member.userId}</span>
        </div>
      </TableCell>
      <TableCell>
        {member.status === 'ACTIVE' ? (
          <StatusBadge tone="success">Active</StatusBadge>
        ) : (
          <StatusBadge tone="neutral">Disabled</StatusBadge>
        )}
      </TableCell>
      <TableCell>
        <div className="flex flex-wrap gap-1">
          {member.roles.map((role) => (
            <Badge key={role} variant="info">
              {roleLabel(role)}
            </Badge>
          ))}
        </div>
      </TableCell>
      <TableCell>
        {isSelf ? (
          <span className="text-xs text-muted-foreground">You cannot change your own roles</span>
        ) : (
          <div className="flex gap-2">
            <Button variant="outline" size="sm" onClick={onEdit} aria-label={`Edit roles of ${name}`}>
              Edit roles
            </Button>
            <Button variant="outline" size="sm" onClick={onRemove} aria-label={`Remove ${name}`}>
              Remove
            </Button>
          </div>
        )}
      </TableCell>
    </TableRow>
  )
}
