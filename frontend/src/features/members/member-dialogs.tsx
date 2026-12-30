import { useMutation, useQueryClient } from '@tanstack/react-query'
import { useState, type FormEvent } from 'react'
import { toast } from 'sonner'
import { toRequestError } from '@/api/request-error'
import { Button } from '@/components/ui/button'
import { Dialog, DialogClose, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from '@/components/ui/dialog'
import { describeError } from '@/features/access/error-messages'
import type { ProjectRole } from '@/features/access/roles'
import { useRefreshGrants } from '@/features/access/use-access'
import { personLabel } from '@/features/session/profile'
import { useCurrentUser, useSession } from '@/features/session/session-context'
import { logDebug } from '@/lib/logger'
import { memberKeys, removeMember, replaceMemberRoles, type Member } from './member-api'
import { RoleCheckboxes } from './role-checkboxes'

type MemberDialogProps = {
  projectId: string
  member: Pick<Member, 'userId' | 'displayName' | 'email' | 'roles'>
  open: boolean
  onOpenChange: (open: boolean) => void
}

function useMemberChange<T>(projectId: string, change: (value: T) => Promise<void>, success: string, onDone: () => void) {
  const queryClient = useQueryClient()
  const user = useCurrentUser()
  const refreshGrants = useRefreshGrants()
  return useMutation({
    mutationFn: change,
    retry: false,
    onSuccess: async () => {
      onDone()
      toast.success(success)
      await queryClient.invalidateQueries({ queryKey: memberKeys.lists(user.id, projectId) })
    },
    onError: (error) => {
      if (toRequestError(error).kind === 'forbidden') void refreshGrants()
    },
  })
}

/** Replaces a member's roles here. Giving the owner role appoints an owner. */
export function MemberRolesDialog({ projectId, member, open, onOpenChange }: MemberDialogProps) {
  const session = useSession()
  const [roles, setRoles] = useState<ProjectRole[]>(member.roles)
  const [rolesError, setRolesError] = useState<string>()
  const name = personLabel(member, member.userId)
  const save = useMemberChange(
    projectId,
    (next: ProjectRole[]) => replaceMemberRoles(session, projectId, member.userId, next),
    `Roles updated for ${name}`,
    () => onOpenChange(false),
  )

  function submit(event: FormEvent) {
    event.preventDefault()
    if (roles.length === 0) {
      setRolesError('Choose at least one role. To take all roles away, remove the member.')
      return
    }
    setRolesError(undefined)
    logDebug('user.action', { action: 'change-member-roles', projectId, userId: member.userId })
    save.mutate(roles)
  }

  return (
    <Dialog
      open={open}
      onOpenChange={(next) => {
        onOpenChange(next)
        if (!next) {
          save.reset()
          setRoles(member.roles)
          setRolesError(undefined)
        }
      }}
    >
      <DialogContent>
        <DialogHeader>
          <DialogTitle>Edit roles</DialogTitle>
          <DialogDescription className="[overflow-wrap:anywhere]">Roles of {name} in this project.</DialogDescription>
        </DialogHeader>
        <form noValidate onSubmit={submit} className="flex flex-col gap-4">
          <RoleCheckboxes value={roles} onChange={setRoles} error={rolesError} />
          {save.isError && (
            <p role="alert" className="text-sm text-destructive [overflow-wrap:anywhere]">
              {describeError(save.error)}
            </p>
          )}
          <DialogFooter>
            <DialogClose asChild>
              <Button variant="outline">Cancel</Button>
            </DialogClose>
            <Button type="submit" disabled={save.isPending}>
              Save roles
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}

export function RemoveMemberDialog({ projectId, member, open, onOpenChange }: MemberDialogProps) {
  const session = useSession()
  const name = personLabel(member, member.userId)
  const remove = useMemberChange(
    projectId,
    () => removeMember(session, projectId, member.userId),
    `${name} was removed from the project`,
    () => onOpenChange(false),
  )

  function submit() {
    logDebug('user.action', { action: 'remove-member', projectId, userId: member.userId })
    remove.mutate()
  }

  return (
    <Dialog
      open={open}
      onOpenChange={(next) => {
        onOpenChange(next)
        if (!next) remove.reset()
      }}
    >
      <DialogContent>
        <DialogHeader>
          <DialogTitle>Remove this member?</DialogTitle>
          <DialogDescription className="[overflow-wrap:anywhere]">
            {name} loses every role in this project. Their account stays, and you can add them again later.
          </DialogDescription>
        </DialogHeader>
        {remove.isError && (
          <p role="alert" className="text-sm text-destructive [overflow-wrap:anywhere]">
            {describeError(remove.error)}
          </p>
        )}
        <DialogFooter>
          <DialogClose asChild>
            <Button variant="outline">Cancel</Button>
          </DialogClose>
          <Button variant="destructive" disabled={remove.isPending} onClick={submit}>
            Remove
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  )
}
