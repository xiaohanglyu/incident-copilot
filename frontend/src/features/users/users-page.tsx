import { useQuery } from '@tanstack/react-query'
import { useState, type FormEvent } from 'react'
import { Link, useSearchParams } from 'react-router'
import { DEFAULT_PAGE_SIZE } from '@/api/pagination'
import { toRequestError } from '@/api/request-error'
import { FormField } from '@/components/form-field'
import { PaginationControls } from '@/components/pagination-controls'
import { EmptyState, ErrorState, LoadingState } from '@/components/states'
import { StatusBadge } from '@/components/status-badge'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { NativeSelect } from '@/components/ui/native-select'
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from '@/components/ui/table'
import { AccessDenied, RequirePermission } from '@/features/access/access-denied'
import { GLOBAL_ROLES, PROJECT_ROLES, roleLabel } from '@/features/access/roles'
import { personLabel } from '@/features/session/profile'
import { useCurrentUser, useSession } from '@/features/session/session-context'
import { fetchUsers, formatTime, userKeys, type UserFilters } from './user-api'

const FILTER_NAMES = ['email', 'displayName', 'role', 'status', 'sort'] as const

const SORTS = [
  { value: '', label: 'Newest first' },
  { value: 'createdAt,asc', label: 'Oldest first' },
  { value: 'displayName,asc', label: 'Name, A to Z' },
  { value: 'displayName,desc', label: 'Name, Z to A' },
  { value: 'lastLoginAt,desc', label: 'Signed in most recently' },
  { value: 'lastLoginAt,asc', label: 'Signed in least recently' },
]

export function UsersPage() {
  return (
    <RequirePermission permission="MANAGE_USERS_AND_ROLES">
      <Users />
    </RequirePermission>
  )
}

/** Filters, sort and page live in the URL, so a view can be refreshed or shared. */
function Users() {
  const session = useSession()
  const me = useCurrentUser()
  const [searchParams, setSearchParams] = useSearchParams()
  const filters: UserFilters = Object.fromEntries(
    FILTER_NAMES.map((name) => [name, searchParams.get(name) ?? undefined]).filter(([, value]) => value),
  )
  const page = Math.max(Number.parseInt(searchParams.get('page') ?? '0', 10) || 0, 0)
  const users = useQuery({
    queryKey: userKeys.list(me.id, filters, page, DEFAULT_PAGE_SIZE),
    queryFn: ({ signal }) => fetchUsers(session, filters, page, DEFAULT_PAGE_SIZE, signal),
  })

  function applyFilters(next: UserFilters) {
    setSearchParams(Object.fromEntries(Object.entries(next).filter(([, value]) => value)) as Record<string, string>)
  }

  function goToPage(next: number) {
    const params = new URLSearchParams(searchParams)
    if (next === 0) params.delete('page')
    else params.set('page', String(next))
    setSearchParams(params)
  }

  if (users.status === 'error' && toRequestError(users.error).kind === 'forbidden') return <AccessDenied />

  return (
    <div className="flex min-w-0 flex-col gap-4">
      <UserFilterForm key={searchParams.toString()} initial={filters} onApply={applyFilters} />
      {users.status === 'pending' && <LoadingState label="Loading users…" />}
      {users.status === 'error' && (
        <ErrorState
          error={toRequestError(users.error)}
          onRetry={toRequestError(users.error).isRetryable ? () => void users.refetch() : undefined}
        />
      )}
      {users.status === 'success' && users.data.content.length === 0 && (
        <EmptyState title="No users match">Filters match whole values, ignoring case for names and emails.</EmptyState>
      )}
      {users.status === 'success' && users.data.content.length > 0 && (
        <>
          <p className="text-sm text-muted-foreground">
            {users.data.totalElements} {users.data.totalElements === 1 ? 'user' : 'users'}
          </p>
          <Table aria-label="Users">
            <TableHeader>
              <TableRow>
                <TableHead>Name</TableHead>
                <TableHead>Email</TableHead>
                <TableHead>Status</TableHead>
                <TableHead>Global roles</TableHead>
                <TableHead>Last sign-in</TableHead>
                <TableHead>Created</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {users.data.content.map((user) => (
                <TableRow key={user.id}>
                  <TableCell>
                    <Link className="font-medium text-primary underline-offset-4 hover:underline" to={`/admin/users/${user.id}`}>
                      {personLabel(user, user.id)}
                    </Link>
                  </TableCell>
                  <TableCell>{user.email ?? '—'}</TableCell>
                  <TableCell>
                    {user.status === 'ACTIVE' ? (
                      <StatusBadge tone="success">Active</StatusBadge>
                    ) : (
                      <StatusBadge tone="neutral">Disabled</StatusBadge>
                    )}
                  </TableCell>
                  <TableCell>
                    {user.globalRoles.length === 0
                      ? 'None'
                      : user.globalRoles.map((role) => (
                          <Badge key={role} variant="info">
                            {roleLabel(role)}
                          </Badge>
                        ))}
                  </TableCell>
                  <TableCell>{formatTime(user.lastLoginAt)}</TableCell>
                  <TableCell>{formatTime(user.createdAt)}</TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
          <PaginationControls page={page} totalPages={users.data.totalPages} onPageChange={goToPage} />
        </>
      )}
    </div>
  )
}

function UserFilterForm({ initial, onApply }: { initial: UserFilters; onApply: (filters: UserFilters) => void }) {
  const [filters, setFilters] = useState<UserFilters>(initial)
  const set = (name: keyof UserFilters) => (event: { target: { value: string } }) =>
    setFilters({ ...filters, [name]: event.target.value })

  function submit(event: FormEvent) {
    event.preventDefault()
    onApply({ ...filters, email: filters.email?.trim(), displayName: filters.displayName?.trim() })
  }

  return (
    <form noValidate onSubmit={submit} className="grid gap-3 rounded-lg border bg-white p-4 sm:grid-cols-2 lg:grid-cols-3">
      <FormField label="Email">
        <Input type="email" value={filters.email ?? ''} onChange={set('email')} autoComplete="off" />
      </FormField>
      <FormField label="Display name">
        <Input value={filters.displayName ?? ''} onChange={set('displayName')} autoComplete="off" />
      </FormField>
      <FormField label="Role">
        <NativeSelect value={filters.role ?? ''} onChange={set('role')}>
          <option value="">Any role</option>
          {[...GLOBAL_ROLES, ...PROJECT_ROLES].map((role) => (
            <option key={role} value={role}>
              {roleLabel(role)}
            </option>
          ))}
        </NativeSelect>
      </FormField>
      <FormField label="Status">
        <NativeSelect value={filters.status ?? ''} onChange={set('status')}>
          <option value="">Any status</option>
          <option value="ACTIVE">Active</option>
          <option value="DISABLED">Disabled</option>
        </NativeSelect>
      </FormField>
      <FormField label="Sort by">
        <NativeSelect value={filters.sort ?? ''} onChange={set('sort')}>
          {SORTS.map((sort) => (
            <option key={sort.value} value={sort.value}>
              {sort.label}
            </option>
          ))}
        </NativeSelect>
      </FormField>
      <div className="flex items-end gap-2">
        <Button type="submit">Apply</Button>
        <Button
          variant="outline"
          onClick={() => {
            setFilters({})
            onApply({})
          }}
        >
          Clear
        </Button>
      </div>
    </form>
  )
}
