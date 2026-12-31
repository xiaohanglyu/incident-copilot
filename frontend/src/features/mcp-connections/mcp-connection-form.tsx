import { Plus, Trash2 } from 'lucide-react'
import { useRef, useState, type FormEvent, type ReactNode } from 'react'
import { FormField } from '@/components/form-field'
import { Button } from '@/components/ui/button'
import { Checkbox } from '@/components/ui/checkbox'
import { Input } from '@/components/ui/input'
import { Textarea } from '@/components/ui/textarea'
import type { McpAuthenticationType } from '@/features/mcp-templates/mcp-template-api'
import type { McpConnectionInput, McpCredentials, McpProposedHeader } from './mcp-connection-api'

const MAX_NAME_LENGTH = 100
const MAX_HEADERS = 20
const KEEP_HINT = 'Leave blank to keep the stored value.'
const NEW_URL_HINT = 'A new URL needs this value again.'

/** What the form starts from: a template, a saved connection or a proposed upgrade. */
export type McpConnectionFormSource = {
  name: string
  description: string | null
  url: string | null
  authenticationType: McpAuthenticationType
  apiKeyHeaderName: string | null
  headers: McpProposedHeader[]
  /** Whether credentials of this authentication type are stored and can be kept. */
  hasStoredCredentials: boolean
}

/** A header row being edited. `storedName` names the stored secret the row can keep. */
type HeaderDraft = { key: number; name: string; value: string; isSecret: boolean; storedName: string | null }

type CredentialField = 'bearerToken' | 'apiKey' | 'username' | 'password'
type McpConnectionDraft = {
  name: string
  description: string
  url: string
  apiKeyHeaderName: string
  headers: HeaderDraft[]
  credentials: Record<CredentialField, string>
}
type DraftErrors = {
  name?: string
  url?: string
  apiKeyHeaderName?: string
  credentials: Partial<Record<CredentialField, string>>
  headerNames: Record<number, string>
  headerValues: Record<number, string>
}

const CREDENTIAL_FIELDS: Record<McpAuthenticationType, { field: CredentialField; label: string }[]> = {
  NONE: [],
  BEARER_TOKEN: [{ field: 'bearerToken', label: 'Bearer token' }],
  API_KEY: [{ field: 'apiKey', label: 'API key' }],
  BASIC: [
    { field: 'username', label: 'Username' },
    { field: 'password', label: 'Password' },
  ],
}

const NO_ERRORS: DraftErrors = { credentials: {}, headerNames: {}, headerValues: {} }

function draftOf(source: McpConnectionFormSource): McpConnectionDraft {
  return {
    name: source.name,
    description: source.description ?? '',
    url: source.url ?? '',
    apiKeyHeaderName: source.apiKeyHeaderName ?? '',
    headers: source.headers.map(({ name, value, isSecret, hasStoredValue }, key) => ({
      key,
      name,
      value: value ?? '',
      isSecret,
      storedName: hasStoredValue ? name : null,
    })),
    credentials: { bearerToken: '', apiKey: '', username: '', password: '' },
  }
}

/** Stored secrets never go to a new URL, so they can be kept only while it stays the same. */
const isUrlKept = (draft: McpConnectionDraft, source: McpConnectionFormSource) => draft.url.trim() === source.url

const canKeepHeader = (header: HeaderDraft, isSameUrl: boolean) =>
  isSameUrl && header.isSecret && header.storedName?.toLowerCase() === header.name.trim().toLowerCase()

const hasEnteredCredentials = (draft: McpConnectionDraft) => Object.values(draft.credentials).some((value) => value !== '')

/** Checks what the form can tell alone. The backend checks the URL and header rules. */
function validateDraft(draft: McpConnectionDraft, source: McpConnectionFormSource): DraftErrors {
  const errors: DraftErrors = { credentials: {}, headerNames: {}, headerValues: {} }
  const isSameUrl = isUrlKept(draft, source)
  const name = draft.name.trim()

  if (name === '') errors.name = 'Enter a name.'
  else if (name.length > MAX_NAME_LENGTH) errors.name = `Use ${MAX_NAME_LENGTH} characters or fewer.`

  if (draft.url.trim() === '') errors.url = 'Enter the server URL.'

  if (source.authenticationType === 'API_KEY' && draft.apiKeyHeaderName.trim() === '') {
    errors.apiKeyHeaderName = 'Enter the header that carries the API key.'
  }

  if (!(source.hasStoredCredentials && isSameUrl) || hasEnteredCredentials(draft)) {
    for (const { field, label } of CREDENTIAL_FIELDS[source.authenticationType]) {
      if (draft.credentials[field] === '') errors.credentials[field] = `${label} is required.`
    }
  }

  const seen = new Set<string>()
  for (const header of draft.headers) {
    const headerName = header.name.trim().toLowerCase()

    if (headerName === '') errors.headerNames[header.key] = 'Enter a header name, or remove this header.'
    else if (seen.has(headerName)) errors.headerNames[header.key] = 'Another header already uses this name.'
    seen.add(headerName)

    if (header.value.trim() === '' && !canKeepHeader(header, isSameUrl)) {
      errors.headerValues[header.key] = 'Enter a value, or remove this header.'
    }
  }
  return errors
}

function hasErrors({ credentials, headerNames, headerValues, ...fields }: DraftErrors) {
  return [fields, credentials, headerNames, headerValues].some((group) => Object.values(group).some(Boolean))
}

function credentialsOf(draft: McpConnectionDraft, type: McpAuthenticationType): McpCredentials | null {
  const { bearerToken, apiKey, username, password } = draft.credentials

  if (!hasEnteredCredentials(draft)) return null

  if (type === 'BEARER_TOKEN') return { bearerToken }

  if (type === 'API_KEY') return { apiKey }

  if (type === 'BASIC') return { username, password }
  return null
}

function inputOf(draft: McpConnectionDraft, type: McpAuthenticationType): McpConnectionInput {
  return {
    name: draft.name.trim(),
    description: draft.description.trim() || null,
    url: draft.url.trim(),
    apiKeyHeaderName: type === 'API_KEY' ? draft.apiKeyHeaderName.trim() : null,
    headers: draft.headers.map(({ name, value, isSecret }) => ({ name: name.trim(), value: value.trim() || null, isSecret })),
    credentials: credentialsOf(draft, type),
  }
}

/**
 * A connection's settings with their validation. The form reads `source` once, so what was
 * typed survives a failed save and a refresh of the page behind it. Secrets stay in this
 * component's state and go only into the request.
 */
export function McpConnectionForm({
  source,
  isUpgrade = false,
  serverError,
  onSubmit,
  actions,
}: {
  source: McpConnectionFormSource
  /** An upgrade leaves the name and description alone. */
  isUpgrade?: boolean
  serverError?: ReactNode
  onSubmit: (input: McpConnectionInput) => void
  actions: ReactNode
}) {
  const [initial] = useState(source)
  const [draft, setDraft] = useState(() => draftOf(source))
  const [errors, setErrors] = useState(NO_ERRORS)
  const nextKey = useRef(draft.headers.length)
  const isSameUrl = isUrlKept(draft, initial)
  const set = (change: Partial<McpConnectionDraft>) => setDraft((current) => ({ ...current, ...change }))

  function setHeader(key: number, change: Partial<HeaderDraft>) {
    setDraft((current) => ({
      ...current,
      headers: current.headers.map((header) => (header.key === key ? { ...header, ...change } : header)),
    }))
  }

  function addHeader() {
    const key = nextKey.current++
    setDraft((current) => ({
      ...current,
      headers: [...current.headers, { key, name: '', value: '', isSecret: false, storedName: null }],
    }))
  }

  function submit(event: FormEvent) {
    event.preventDefault()
    const found = validateDraft(draft, initial)
    setErrors(found)

    if (!hasErrors(found)) onSubmit(inputOf(draft, initial.authenticationType))
  }

  function credentialHint() {
    if (!initial.hasStoredCredentials) return undefined
    return isSameUrl ? KEEP_HINT : NEW_URL_HINT
  }

  function headerHint(header: HeaderDraft) {
    if (canKeepHeader(header, isSameUrl)) return KEEP_HINT
    return canKeepHeader(header, true) ? NEW_URL_HINT : undefined
  }

  return (
    <form noValidate autoComplete="off" onSubmit={submit} className="flex min-w-0 flex-col gap-4">
      {!isUpgrade && (
        <>
          <FormField label="Name" error={errors.name}>
            <Input value={draft.name} autoComplete="off" onChange={(event) => set({ name: event.target.value })} />
          </FormField>
          <FormField label="Description" hint="Optional">
            <Textarea rows={2} value={draft.description} onChange={(event) => set({ description: event.target.value })} />
          </FormField>
        </>
      )}
      <FormField label="Server URL" error={errors.url}>
        <Input type="url" value={draft.url} autoComplete="off" onChange={(event) => set({ url: event.target.value })} />
      </FormField>
      {initial.authenticationType === 'API_KEY' && (
        <FormField label="API key header" hint="The header that carries the key." error={errors.apiKeyHeaderName}>
          <Input
            value={draft.apiKeyHeaderName}
            autoComplete="off"
            onChange={(event) => set({ apiKeyHeaderName: event.target.value })}
          />
        </FormField>
      )}
      {CREDENTIAL_FIELDS[initial.authenticationType].map(({ field, label }) => (
        <FormField key={field} label={label} hint={credentialHint()} error={errors.credentials[field]}>
          <Input
            type={field === 'username' ? 'text' : 'password'}
            value={draft.credentials[field]}
            autoComplete={field === 'username' ? 'off' : 'new-password'}
            onChange={(event) => set({ credentials: { ...draft.credentials, [field]: event.target.value } })}
          />
        </FormField>
      ))}

      <fieldset className="flex min-w-0 flex-col gap-3">
        <legend className="mb-1.5 text-sm font-medium">Headers</legend>
        <p className="text-sm text-muted-foreground">
          Optional. Sent in addition to authentication. The value of a secret header is never shown again.
        </p>
        {draft.headers.map((header, index) => (
          <div
            key={header.key}
            role="group"
            aria-label={`Header ${index + 1}`}
            className="flex min-w-0 flex-col gap-3 rounded-md border p-3"
          >
            <FormField label="Header name" error={errors.headerNames[header.key]}>
              <Input
                value={header.name}
                autoComplete="off"
                onChange={(event) => setHeader(header.key, { name: event.target.value })}
              />
            </FormField>
            <FormField label="Header value" hint={headerHint(header)} error={errors.headerValues[header.key]}>
              <Input
                type={header.isSecret ? 'password' : 'text'}
                value={header.value}
                autoComplete={header.isSecret ? 'new-password' : 'off'}
                onChange={(event) => setHeader(header.key, { value: event.target.value })}
              />
            </FormField>
            <div className="flex flex-wrap items-center justify-between gap-2">
              <label className="flex items-center gap-2 text-sm">
                <Checkbox
                  checked={header.isSecret}
                  // Turning "Secret" off must not reveal a value typed as a secret.
                  onChange={(event) =>
                    setHeader(header.key, event.target.checked ? { isSecret: true } : { isSecret: false, value: '' })
                  }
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
