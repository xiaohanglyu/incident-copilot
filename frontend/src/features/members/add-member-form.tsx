import { useState, type FormEvent } from 'react'
import { toRequestError } from '@/api/request-error'
import { FormField } from '@/components/form-field'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { describeError, errorCode } from '@/features/access/error-messages'
import type { ProjectRole } from '@/features/access/roles'
import { parseMemberIdentifier, type Member, type MemberIdentifier } from './member-api'
import { RoleCheckboxes } from './role-checkboxes'

type FormErrors = { identifier?: string; roles?: string; form?: string }

/** Where each failed addition is explained. The roles stay selected whatever happens. */
export function errorsForFailedAddition(error: unknown): FormErrors {
  const code = errorCode(error)
  const message = describeError(error)
  if (code === 'INVALID_ROLE' || code === 'INVALID_ROLE_SCOPE') return { roles: message }
  if (
    code === 'AMBIGUOUS_EMAIL' ||
    code === 'USER_NOT_FOUND' ||
    code === 'USER_DISABLED' ||
    code === 'SELF_MODIFICATION_NOT_ALLOWED' ||
    code === 'INVALID_REQUEST'
  ) {
    return { identifier: message }
  }
  return { form: message }
}

/**
 * One "Email or user ID" field and the roles to give. It never searches the user
 * directory: the backend resolves the identifier, and says only whether it worked.
 */
export function AddMemberForm({
  onAdd,
  onEditExisting,
}: {
  /** Resolves with the new member, or rejects with the request's error. */
  onAdd: (identifier: MemberIdentifier, roles: ProjectRole[]) => Promise<Member>
  /** Opens role editing for someone who turned out to be a member already. */
  onEditExisting?: (identifier: MemberIdentifier) => void
}) {
  const [identifier, setIdentifier] = useState('')
  const [roles, setRoles] = useState<ProjectRole[]>([])
  const [errors, setErrors] = useState<FormErrors>({})
  const [existing, setExisting] = useState<MemberIdentifier | null>(null)
  const [isSubmitting, setSubmitting] = useState(false)

  async function submit(event: FormEvent) {
    event.preventDefault()
    setExisting(null)
    const parsed = parseMemberIdentifier(identifier)
    const found: FormErrors = {}
    if ('error' in parsed) found.identifier = parsed.error
    if (roles.length === 0) found.roles = 'Choose at least one role.'
    setErrors(found)
    if ('error' in parsed || found.roles) return

    setSubmitting(true)
    try {
      await onAdd(parsed, roles)
      setIdentifier('')
      setRoles([])
    } catch (error) {
      if (toRequestError(error).kind === 'cancelled') return
      setErrors(errorsForFailedAddition(error))
      if (errorCode(error) === 'ALREADY_PROJECT_MEMBER') setExisting(parsed)
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <form noValidate onSubmit={(event) => void submit(event)} className="flex flex-col gap-4 rounded-lg border bg-white p-4">
      <h3 className="font-semibold">Add a member</h3>
      <FormField
        label="Email or user ID"
        hint="The exact email address of an existing account, or the user ID they can copy from their account."
        error={errors.identifier}
      >
        <Input
          value={identifier}
          autoComplete="off"
          autoCapitalize="none"
          spellCheck={false}
          onChange={(event) => setIdentifier(event.target.value)}
        />
      </FormField>
      <RoleCheckboxes value={roles} onChange={setRoles} error={errors.roles} />
      {errors.form && (
        <div role="alert" className="flex flex-col items-start gap-2 text-sm text-destructive [overflow-wrap:anywhere]">
          <p>{errors.form}</p>
          {existing && onEditExisting && (
            <Button variant="outline" size="sm" onClick={() => onEditExisting(existing)}>
              Edit their roles
            </Button>
          )}
        </div>
      )}
      <Button type="submit" className="self-start" disabled={isSubmitting}>
        Add member
      </Button>
    </form>
  )
}
