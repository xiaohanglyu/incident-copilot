import { useDeferredValue, useEffect, useState, type FormEvent, type ReactNode } from 'react'
import { useBlocker } from 'react-router'
import { FormField } from '@/components/form-field'
import { MarkdownContent } from '@/components/markdown-content'
import { Button } from '@/components/ui/button'
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from '@/components/ui/dialog'
import { Input } from '@/components/ui/input'
import { NativeSelect } from '@/components/ui/native-select'
import { Textarea } from '@/components/ui/textarea'
import { DOCUMENT_TYPES, splitTags, type DocumentContent, type DocumentDraft, type DocumentType } from './knowledge-api'
import { MAX_DESCRIPTION_LENGTH } from './knowledge-base-dialogs'
import { documentTypeLabel } from './knowledge-labels'

export const MAX_TITLE_LENGTH = 200
export const MAX_BODY_LENGTH = 200_000
export const MAX_TAGS = 20
export const MAX_TAG_LENGTH = 50

export type ContentErrors = Partial<Record<keyof DocumentContent, string>>

export const emptyContent: DocumentContent = { title: '', description: '', type: 'GENERAL', tags: '', body: '' }

/** A saved draft as the form shows it. */
export function contentOf(draft: DocumentDraft): DocumentContent {
  return {
    title: draft.title,
    description: draft.description ?? '',
    type: draft.type,
    tags: draft.tags.join('\n'),
    body: draft.body,
  }
}

export function isSameContent(left: DocumentContent, right: DocumentContent) {
  return (Object.keys(left) as (keyof DocumentContent)[]).every((field) => left[field] === right[field])
}

export function validateContent(content: DocumentContent): ContentErrors {
  const errors: ContentErrors = {}
  const title = content.title.trim()
  if (title === '') errors.title = 'Enter a title.'
  else if (title.length > MAX_TITLE_LENGTH) errors.title = `Use ${MAX_TITLE_LENGTH} characters or fewer.`

  if (content.description.trim().length > MAX_DESCRIPTION_LENGTH) {
    errors.description = `Use ${MAX_DESCRIPTION_LENGTH} characters or fewer.`
  }

  const tags = splitTags(content.tags)
  if (tags.length > MAX_TAGS) errors.tags = `Use ${MAX_TAGS} tags or fewer.`
  else if (tags.some((tag) => tag.length > MAX_TAG_LENGTH)) {
    errors.tags = `Keep each tag to ${MAX_TAG_LENGTH} characters or fewer.`
  }

  if (content.body.length > MAX_BODY_LENGTH) errors.body = `Use ${MAX_BODY_LENGTH} characters or fewer.`
  return errors
}

/**
 * A document's content with a live preview. The page that owns the content decides what
 * counts as unsaved; while something is, leaving the page asks first.
 */
export function DocumentDraftForm({
  content,
  onChange,
  hasUnsavedChanges,
  children,
  serverError,
  onSubmit,
  actions,
}: {
  content: DocumentContent
  onChange: (content: DocumentContent) => void
  hasUnsavedChanges: boolean
  /** Fields shown before the content's own. */
  children?: ReactNode
  serverError?: ReactNode
  onSubmit: () => void
  actions: ReactNode
}) {
  const [errors, setErrors] = useState<ContentErrors>({})
  // Typing stays responsive in a long document; the preview catches up.
  const previewedBody = useDeferredValue(content.body)

  function submit(event: FormEvent) {
    event.preventDefault()
    const found = validateContent(content)
    setErrors(found)
    if (Object.keys(found).length === 0) onSubmit()
  }

  return (
    <form noValidate onSubmit={submit} className="flex min-w-0 flex-col gap-4 rounded-lg border bg-white p-4">
      {children}
      <FormField label="Title" error={errors.title}>
        <Input value={content.title} onChange={(event) => onChange({ ...content, title: event.target.value })} />
      </FormField>
      <FormField label="Type" error={errors.type}>
        <NativeSelect
          value={content.type}
          onChange={(event) => onChange({ ...content, type: event.target.value as DocumentType })}
        >
          {DOCUMENT_TYPES.map((type) => (
            <option key={type} value={type}>
              {documentTypeLabel(type)}
            </option>
          ))}
        </NativeSelect>
      </FormField>
      <FormField label="Description" hint="Optional" error={errors.description}>
        <Textarea
          rows={2}
          value={content.description}
          onChange={(event) => onChange({ ...content, description: event.target.value })}
        />
      </FormField>
      <FormField label="Tags" hint="Optional. One per line." error={errors.tags}>
        <Textarea rows={2} value={content.tags} onChange={(event) => onChange({ ...content, tags: event.target.value })} />
      </FormField>
      <div className="grid min-w-0 grid-cols-1 gap-4 lg:grid-cols-2">
        <FormField label="Markdown" error={errors.body}>
          <Textarea
            rows={20}
            className="font-mono"
            value={content.body}
            onChange={(event) => onChange({ ...content, body: event.target.value })}
          />
        </FormField>
        <section aria-label="Preview" className="flex min-w-0 flex-col gap-1.5">
          <p className="text-sm font-medium">Preview</p>
          <div className="min-w-0 grow rounded-md border p-3 text-sm">
            {previewedBody.trim() === '' ? (
              <p className="text-muted-foreground">Nothing to preview yet.</p>
            ) : (
              <MarkdownContent text={previewedBody} />
            )}
          </div>
        </section>
      </div>
      {serverError && (
        <div role="alert" className="flex flex-col items-start gap-2 text-sm [overflow-wrap:anywhere] text-destructive">
          {serverError}
        </div>
      )}
      {actions}
      <UnsavedChangesGuard hasUnsavedChanges={hasUnsavedChanges} />
    </form>
  )
}

/** Asks before a link, the back button, a reload or closing the tab loses unsaved edits. */
function UnsavedChangesGuard({ hasUnsavedChanges }: { hasUnsavedChanges: boolean }) {
  const blocker = useBlocker(
    ({ currentLocation, nextLocation }) => hasUnsavedChanges && currentLocation.pathname !== nextLocation.pathname,
  )

  useEffect(() => {
    if (!hasUnsavedChanges) return
    const warn = (event: BeforeUnloadEvent) => event.preventDefault()
    window.addEventListener('beforeunload', warn)
    return () => window.removeEventListener('beforeunload', warn)
  }, [hasUnsavedChanges])

  if (blocker.state !== 'blocked') return null
  return (
    <Dialog open onOpenChange={(open) => !open && blocker.reset()}>
      <DialogContent>
        <DialogHeader>
          <DialogTitle>Leave without saving?</DialogTitle>
          <DialogDescription>Your unsaved edits to this document will be lost.</DialogDescription>
        </DialogHeader>
        <DialogFooter>
          <Button type="button" variant="outline" onClick={() => blocker.reset()}>
            Keep editing
          </Button>
          <Button type="button" variant="destructive" onClick={() => blocker.proceed()}>
            Leave without saving
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  )
}
