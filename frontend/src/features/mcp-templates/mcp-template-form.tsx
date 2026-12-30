import { Plus, Trash2 } from 'lucide-react'
import { useRef, useState, type FormEvent, type ReactNode } from 'react'
import { FormField } from '@/components/form-field'
import { Button } from '@/components/ui/button'
import { Checkbox } from '@/components/ui/checkbox'
import { Input } from '@/components/ui/input'
import { NativeSelect } from '@/components/ui/native-select'
import { Textarea } from '@/components/ui/textarea'
import {
  AUTHENTICATION_TYPES,
  authenticationLabel,
  type McpAuthenticationType,
  type McpTemplate,
  type McpTemplateInput,
} from './mcp-template-api'

export const MAX_NAME_LENGTH = 100
export const MAX_HEADERS = 20

/** A header row being edited. `key` tells rows apart while their names change. */
type HeaderDraft = { key: number; name: string; defaultValue: string; isSecret: boolean }

/** What an admin fills in. Empty strings mean "not given". */
type McpTemplateDraft = {
  name: string
  description: string
  defaultUrl: string
  authenticationType: McpAuthenticationType | ''
  headers: HeaderDraft[]
}

type DraftErrors = { name?: string; authenticationType?: string; headers: Record<number, string> }

function draftOf(template?: McpTemplate): McpTemplateDraft {
  if (!template) return { name: '', description: '', defaultUrl: '', authenticationType: '', headers: [] }
  const { description, defaultUrl, authenticationType, headers } = template.latestVersion
  return {
    name: template.name,
    description: description ?? '',
    defaultUrl: defaultUrl ?? '',
    authenticationType,
    headers: headers.map((header, key) => ({ ...header, key, defaultValue: header.defaultValue ?? '' })),
  }
}

/** Checks what the form can tell alone. The backend checks the URL and header rules. */
function validateDraft(draft: McpTemplateDraft): DraftErrors {
  const errors: DraftErrors = { headers: {} }
  const name = draft.name.trim()
  if (name === '') errors.name = 'Enter a name.'
  else if (name.length > MAX_NAME_LENGTH) errors.name = `Use ${MAX_NAME_LENGTH} characters or fewer.`

  if (draft.authenticationType === '') errors.authenticationType = 'Choose how projects authenticate.'

  const seen = new Set<string>()
  for (const header of draft.headers) {
    const headerName = header.name.trim().toLowerCase()
    if (headerName === '') errors.headers[header.key] = 'Enter a header name, or remove this header.'
    else if (seen.has(headerName)) errors.headers[header.key] = 'Another header already uses this name.'
    seen.add(headerName)
  }
  return errors
}

function inputOf(draft: McpTemplateDraft, authenticationType: McpAuthenticationType): McpTemplateInput {
  return {
    name: draft.name.trim(),
    description: draft.description.trim() || null,
    defaultUrl: draft.defaultUrl.trim() || null,
    authenticationType,
    headers: draft.headers.map(({ name, defaultValue, isSecret }) => ({
      name: name.trim(),
      defaultValue: isSecret ? null : defaultValue.trim() || null,
      isSecret,
    })),
  }
}

/**
 * A template's settings with their validation. The form reads `template` once, so what
 * was typed survives a failed save and a refresh of the page behind it.
 */
export function McpTemplateForm({
  template,
  serverError,
  onSubmit,
  actions,
}: {
  template?: McpTemplate
  serverError?: ReactNode
  onSubmit: (input: McpTemplateInput) => void
  actions: ReactNode
}) {
  const [draft, setDraft] = useState(() => draftOf(template))
  const [errors, setErrors] = useState<DraftErrors>({ headers: {} })
  const nextKey = useRef(draft.headers.length)
  const set = (change: Partial<McpTemplateDraft>) => setDraft((current) => ({ ...current, ...change }))

  function setHeader(key: number, change: Partial<HeaderDraft>) {
    setDraft((current) => ({
      ...current,
      headers: current.headers.map((header) => (header.key === key ? { ...header, ...change } : header)),
    }))
  }

  function addHeader() {
    const key = nextKey.current++
    setDraft((current) => ({ ...current, headers: [...current.headers, { key, name: '', defaultValue: '', isSecret: false }] }))
  }

  function submit(event: FormEvent) {
    event.preventDefault()
    const found = validateDraft(draft)
    setErrors(found)
    if (found.name || draft.authenticationType === '' || Object.keys(found.headers).length > 0) return
    onSubmit(inputOf(draft, draft.authenticationType))
  }

  return (
    <form noValidate onSubmit={submit} className="flex min-w-0 flex-col gap-4">
      <FormField label="Name" error={errors.name}>
        <Input value={draft.name} autoComplete="off" onChange={(event) => set({ name: event.target.value })} />
      </FormField>
      <FormField label="Description" hint="Optional">
        <Textarea rows={2} value={draft.description} onChange={(event) => set({ description: event.target.value })} />
      </FormField>
      <FormField label="Default server URL" hint="Optional. Projects start with this URL and can change it.">
        <Input
          type="url"
          value={draft.defaultUrl}
          autoComplete="off"
          onChange={(event) => set({ defaultUrl: event.target.value })}
        />
      </FormField>
      <FormField label="Authentication" hint="Each project supplies its own credentials." error={errors.authenticationType}>
        <NativeSelect
          value={draft.authenticationType}
          onChange={(event) => set({ authenticationType: event.target.value as McpAuthenticationType | '' })}
        >
          <option value="">Choose a type</option>
          {AUTHENTICATION_TYPES.map((type) => (
            <option key={type} value={type}>
              {authenticationLabel(type)}
            </option>
          ))}
        </NativeSelect>
      </FormField>

      <fieldset className="flex min-w-0 flex-col gap-3">
        <legend className="mb-1.5 text-sm font-medium">Headers</legend>
        <p className="text-sm text-muted-foreground">
          Optional. Sent in addition to authentication. A secret header has no default: each project enters its value.
        </p>
        {draft.headers.map((header, index) => (
          <div
            key={header.key}
            role="group"
            aria-label={`Header ${index + 1}`}
            className="flex min-w-0 flex-col gap-3 rounded-md border p-3"
          >
            <FormField label="Header name" error={errors.headers[header.key]}>
              <Input
                value={header.name}
                autoComplete="off"
                onChange={(event) => setHeader(header.key, { name: event.target.value })}
              />
            </FormField>
            {!header.isSecret && (
              <FormField label="Default value" hint="Optional">
                <Input
                  value={header.defaultValue}
                  autoComplete="off"
                  onChange={(event) => setHeader(header.key, { defaultValue: event.target.value })}
                />
              </FormField>
            )}
            <div className="flex flex-wrap items-center justify-between gap-2">
              <label className="flex items-center gap-2 text-sm">
                <Checkbox
                  checked={header.isSecret}
                  onChange={(event) => setHeader(header.key, { isSecret: event.target.checked, defaultValue: '' })}
                />
                Secret
              </label>
              <Button
                variant="outline"
                size="sm"
                aria-label={`Remove header ${index + 1}`}
                onClick={() => set({ headers: draft.headers.filter((candidate) => candidate.key !== header.key) })}
              >
                <Trash2 aria-hidden="true" />
                Remove
              </Button>
            </div>
          </div>
        ))}
        {draft.headers.length < MAX_HEADERS && (
          <Button variant="outline" size="sm" className="self-start" onClick={addHeader}>
            <Plus aria-hidden="true" />
            Add header
          </Button>
        )}
      </fieldset>

      {serverError}
      {actions}
    </form>
  )
}
