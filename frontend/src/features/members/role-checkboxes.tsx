import { useId } from 'react'
import { Checkbox } from '@/components/ui/checkbox'
import { PROJECT_ROLES, roleDescription, roleLabel, type ProjectRole } from '@/features/access/roles'

/** Project roles as checkboxes, with the error for the group below them. */
export function RoleCheckboxes({
  value,
  onChange,
  error,
  legend = 'Roles',
}: {
  value: ProjectRole[]
  onChange: (roles: ProjectRole[]) => void
  error?: string
  legend?: string
}) {
  const errorId = useId()
  return (
    <fieldset className="flex flex-col gap-2" aria-describedby={error ? errorId : undefined} aria-invalid={error ? true : undefined}>
      <legend className="mb-1 text-sm font-medium">{legend}</legend>
      {PROJECT_ROLES.map((role) => (
        <label key={role} className="flex min-h-10 items-start gap-3 rounded-md border bg-white p-2">
          <Checkbox
            className="mt-0.5"
            checked={value.includes(role)}
            onChange={(event) =>
              onChange(event.target.checked ? PROJECT_ROLES.filter((r) => r === role || value.includes(r)) : value.filter((r) => r !== role))
            }
          />
          <span className="flex flex-col">
            <span className="text-sm font-medium">{roleLabel(role)}</span>
            <span className="text-xs text-muted-foreground">{roleDescription(role)}</span>
          </span>
        </label>
      ))}
      {error && (
        <p id={errorId} className="text-sm text-destructive">
          {error}
        </p>
      )}
    </fieldset>
  )
}
