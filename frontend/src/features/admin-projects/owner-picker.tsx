import { useQuery } from '@tanstack/react-query'
import { X } from 'lucide-react'
import { useState } from 'react'
import { listQueryOptions } from '@/api/queries'
import { toRequestError } from '@/api/request-error'
import { FormField } from '@/components/form-field'
import { StatusBadge } from '@/components/status-badge'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { parseMemberIdentifier } from '@/features/members/member-api'
import { personLabel } from '@/features/session/profile'
import { useCurrentUser, useSession } from '@/features/session/session-context'
import { userList, type UserFilters, type UserSummary } from '@/features/users/user-api'

export type Owner = Pick<UserSummary, 'id' | 'displayName' | 'email'>

/**
 * Finds initial owners in the admin user directory by exact email or user ID. Only
 * active accounts can be picked; the project is created with their IDs.
 */
export function OwnerPicker({
  owners,
  onChange,
  error,
}: {
  owners: Owner[]
  onChange: (owners: Owner[]) => void
  error?: string
}) {
  const session = useSession()
  const me = useCurrentUser()
  const [input, setInput] = useState('')
  const [lookup, setLookup] = useState<UserFilters | null>(null)
  const [inputError, setInputError] = useState<string>()
  const results = useQuery({
    ...listQueryOptions(session, userList(me.id), { filters: lookup ?? {}, page: 0, size: 10 }),
    enabled: lookup !== null,
  })

  function find() {
    const parsed = parseMemberIdentifier(input)
    if ('error' in parsed) {
      setInputError(parsed.error)
      setLookup(null)
      return
    }
    setInputError(undefined)
    setLookup('userId' in parsed ? { id: parsed.userId } : { email: parsed.email })
  }

  const add = (user: UserSummary) => {
    onChange([...owners, { id: user.id, displayName: user.displayName, email: user.email }])
    setInput('')
    setLookup(null)
  }

  return (
    <div className="flex flex-col gap-3">
      <div className="flex flex-col gap-2 sm:flex-row sm:items-end">
        <div className="min-w-0 flex-1">
          <FormField label="Find an owner by email or user ID" error={inputError ?? error}>
            <Input
              value={input}
              autoComplete="off"
              autoCapitalize="none"
              spellCheck={false}
              onChange={(event) => setInput(event.target.value)}
              onKeyDown={(event) => {
                if (event.key === 'Enter') {
                  event.preventDefault()
                  find()
                }
              }}
            />
          </FormField>
        </div>
        <Button variant="outline" onClick={find}>
          Find
        </Button>
      </div>

      {lookup && results.status === 'pending' && <p role="status" className="text-sm text-muted-foreground">Searching…</p>}
      {lookup && results.status === 'error' && (
        <p role="alert" className="text-sm text-destructive [overflow-wrap:anywhere]">
          {toRequestError(results.error).message}
        </p>
      )}
      {lookup && results.status === 'success' && results.data.content.length === 0 && (
        <p role="status" className="text-sm text-muted-foreground">
          No account matches. The person must sign in once before they can own a project.
        </p>
      )}
      {lookup && results.status === 'success' && results.data.content.length > 0 && (
        <ul aria-label="Matching accounts" className="flex flex-col gap-2">
          {results.data.content.map((user) => {
            const isPicked = owners.some((owner) => owner.id === user.id)
            const reason =
              user.status !== 'ACTIVE'
                ? 'Disabled accounts cannot own projects'
                : user.id === me.id
                  ? 'You cannot make yourself an owner'
                  : isPicked
                    ? 'Already chosen'
                    : null
            return (
              <li key={user.id} className="flex flex-wrap items-center justify-between gap-2 rounded-md border p-2 text-sm">
                <span className="flex min-w-0 flex-col">
                  <span className="font-medium [overflow-wrap:anywhere]">{personLabel(user, user.id)}</span>
                  <span className="font-mono text-xs text-muted-foreground [overflow-wrap:anywhere]">{user.id}</span>
                  {user.status !== 'ACTIVE' && <StatusBadge tone="neutral">Disabled</StatusBadge>}
                </span>
                {reason ? (
                  <span className="text-xs text-muted-foreground">{reason}</span>
                ) : (
                  <Button size="sm" onClick={() => add(user)}>
                    Add as owner
                  </Button>
                )}
              </li>
            )
          })}
        </ul>
      )}

      <div className="flex flex-col gap-1">
        <p className="text-sm font-medium">Initial owners</p>
        {owners.length === 0 ? (
          <p className="text-sm text-muted-foreground">None chosen yet.</p>
        ) : (
          <ul aria-label="Initial owners" className="flex flex-wrap gap-2">
            {owners.map((owner) => (
              <li key={owner.id} className="flex items-center gap-1 rounded-md border bg-muted py-1 pr-1 pl-2 text-sm">
                <span className="[overflow-wrap:anywhere]">{personLabel(owner, owner.id)}</span>
                <Button
                  variant="ghost"
                  size="icon"
                  className="size-8"
                  aria-label={`Remove ${personLabel(owner, owner.id)} from owners`}
                  onClick={() => onChange(owners.filter((other) => other.id !== owner.id))}
                >
                  <X aria-hidden="true" />
                </Button>
              </li>
            ))}
          </ul>
        )}
      </div>
    </div>
  )
}
