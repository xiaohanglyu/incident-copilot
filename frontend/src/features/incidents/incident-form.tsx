import { useState, type FormEvent, type ReactNode } from 'react'
import { FormField } from '@/components/form-field'
import { Input } from '@/components/ui/input'
import { NativeSelect } from '@/components/ui/native-select'
import { Textarea } from '@/components/ui/textarea'
import { SEVERITIES, splitServices, type Incident, type IncidentDraft } from './incident-api'
import { severityMeaning } from './incident-labels'

export const MAX_TITLE_LENGTH = 200
export const MAX_TEXT_LENGTH = 10_000
export const MAX_SERVICES = 20
export const MAX_SERVICE_LENGTH = 100

export type DraftErrors = Partial<Record<keyof IncidentDraft, string>>

export const emptyDraft: IncidentDraft = {
  title: '',
  description: '',
  severity: '',
  affectedServices: '',
  symptoms: '',
  occurredAt: '',
  additionalContext: '',
}

/** The incident's details as the form shows them. */
export function draftOf(incident: Incident): IncidentDraft {
  return {
    title: incident.title,
    description: incident.description,
    severity: incident.severity,
    affectedServices: incident.affectedServices.join(', '),
    symptoms: incident.symptoms ?? '',
    occurredAt: incident.occurredAt ? toLocalInput(incident.occurredAt) : '',
    additionalContext: incident.additionalContext ?? '',
  }
}

/** An ISO time as a datetime-local value in the browser's time zone. */
function toLocalInput(iso: string) {
  const date = new Date(iso)
  const pad = (value: number) => String(value).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}T${pad(date.getHours())}:${pad(date.getMinutes())}`
}

export function validateDraft(draft: IncidentDraft): DraftErrors {
  const errors: DraftErrors = {}
  const title = draft.title.trim()
  if (title === '') errors.title = 'Enter a title.'
  else if (title.length > MAX_TITLE_LENGTH) errors.title = `Use ${MAX_TITLE_LENGTH} characters or fewer.`

  const description = draft.description.trim()
  if (description === '') errors.description = 'Describe what is happening.'
  else if (description.length > MAX_TEXT_LENGTH) errors.description = `Use ${MAX_TEXT_LENGTH} characters or fewer.`

  if (draft.severity === '') errors.severity = 'Choose a severity.'

  const services = splitServices(draft.affectedServices)
  if (services.length > MAX_SERVICES) errors.affectedServices = `Name ${MAX_SERVICES} services or fewer.`
  else if (services.some((service) => service.length > MAX_SERVICE_LENGTH)) {
    errors.affectedServices = `Keep each service name to ${MAX_SERVICE_LENGTH} characters or fewer.`
  }

  if (draft.symptoms.trim().length > MAX_TEXT_LENGTH) errors.symptoms = `Use ${MAX_TEXT_LENGTH} characters or fewer.`
  if (draft.additionalContext.trim().length > MAX_TEXT_LENGTH) {
    errors.additionalContext = `Use ${MAX_TEXT_LENGTH} characters or fewer.`
  }
  if (draft.occurredAt !== '' && Number.isNaN(new Date(draft.occurredAt).getTime())) {
    errors.occurredAt = 'Enter a valid date and time, or leave it empty.'
  }
  return errors
}

/**
 * Every incident detail with its own validation. The input stays as typed after an
 * error, from this form or from the server.
 */
export function IncidentForm({
  initial,
  serverError,
  onSubmit,
  actions,
}: {
  initial: IncidentDraft
  serverError?: ReactNode
  onSubmit: (draft: IncidentDraft) => void
  actions: ReactNode
}) {
  const [draft, setDraft] = useState(initial)
  const [errors, setErrors] = useState<DraftErrors>({})
  const set = (field: keyof IncidentDraft) => (value: string) => setDraft((current) => ({ ...current, [field]: value }))

  function submit(event: FormEvent) {
    event.preventDefault()
    const found = validateDraft(draft)
    setErrors(found)
    if (Object.keys(found).length === 0) onSubmit(draft)
  }

  return (
    <form noValidate onSubmit={submit} className="flex min-w-0 flex-col gap-4">
      <FormField label="Title" error={errors.title}>
        <Input value={draft.title} onChange={(event) => set('title')(event.target.value)} />
      </FormField>
      <FormField label="Severity" error={errors.severity}>
        <NativeSelect value={draft.severity} onChange={(event) => set('severity')(event.target.value)}>
          <option value="">Choose a severity</option>
          {SEVERITIES.map((severity) => (
            <option key={severity} value={severity}>
              {severityMeaning(severity)}
            </option>
          ))}
        </NativeSelect>
      </FormField>
      <FormField label="Description" error={errors.description}>
        <Textarea rows={4} value={draft.description} onChange={(event) => set('description')(event.target.value)} />
      </FormField>
      <FormField
        label="Affected services"
        hint="Optional. Separate names with commas. Leave empty if you don't know yet."
        error={errors.affectedServices}
      >
        <Input value={draft.affectedServices} onChange={(event) => set('affectedServices')(event.target.value)} />
      </FormField>
      <FormField label="Symptoms" hint="Optional" error={errors.symptoms}>
        <Textarea rows={3} value={draft.symptoms} onChange={(event) => set('symptoms')(event.target.value)} />
      </FormField>
      <FormField label="Started at" hint="Optional. Your local time. Leave empty if unknown." error={errors.occurredAt}>
        <Input type="datetime-local" value={draft.occurredAt} onChange={(event) => set('occurredAt')(event.target.value)} />
      </FormField>
      <FormField label="Additional context" hint="Optional" error={errors.additionalContext}>
        <Textarea
          rows={3}
          value={draft.additionalContext}
          onChange={(event) => set('additionalContext')(event.target.value)}
        />
      </FormField>
      {serverError && (
        <div role="alert" className="text-sm [overflow-wrap:anywhere] text-destructive">
          {serverError}
        </div>
      )}
      {actions}
    </form>
  )
}
