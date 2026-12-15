import { useState, type FormEvent, type ReactNode } from 'react'
import { FormField } from '@/components/form-field'
import { Input } from '@/components/ui/input'
import { Textarea } from '@/components/ui/textarea'
import type { ProjectDetails } from './project-api'

export const MAX_PROJECT_NAME_LENGTH = 100

export type DetailsErrors = { name?: string }

export function validateDetails(details: ProjectDetails): DetailsErrors {
  const name = details.name.trim()
  if (name === '') return { name: 'Enter a project name.' }
  if (name.length > MAX_PROJECT_NAME_LENGTH) return { name: `Use ${MAX_PROJECT_NAME_LENGTH} characters or fewer.` }
  return {}
}

/** Name and description fields with their own validation. The caller adds actions. */
export function ProjectDetailsFields({
  details,
  errors,
  onChange,
}: {
  details: ProjectDetails
  errors: DetailsErrors
  onChange: (details: ProjectDetails) => void
}) {
  return (
    <>
      <FormField label="Project name" error={errors.name}>
        <Input
          value={details.name}
          maxLength={MAX_PROJECT_NAME_LENGTH + 20}
          onChange={(event) => onChange({ ...details, name: event.target.value })}
        />
      </FormField>
      <FormField label="Description" hint="Optional">
        <Textarea
          value={details.description}
          rows={3}
          onChange={(event) => onChange({ ...details, description: event.target.value })}
        />
      </FormField>
    </>
  )
}

/** A complete details form: validates, then hands valid details to onSubmit. */
export function ProjectDetailsForm({
  initial,
  serverError,
  nameError,
  onSubmit,
  actions,
}: {
  initial: ProjectDetails
  serverError?: string
  nameError?: string
  onSubmit: (details: ProjectDetails) => void
  actions: ReactNode
}) {
  const [details, setDetails] = useState(initial)
  const [errors, setErrors] = useState<DetailsErrors>({})

  function submit(event: FormEvent) {
    event.preventDefault()
    const found = validateDetails(details)
    setErrors(found)
    if (!found.name) onSubmit(details)
  }

  return (
    <form noValidate onSubmit={submit} className="flex flex-col gap-4">
      <ProjectDetailsFields details={details} errors={{ name: errors.name ?? nameError }} onChange={setDetails} />
      {serverError && (
        <p role="alert" className="text-sm text-destructive [overflow-wrap:anywhere]">
          {serverError}
        </p>
      )}
      {actions}
    </form>
  )
}
