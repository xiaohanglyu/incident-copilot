import { useMutation, useQuery } from '@tanstack/react-query'
import { useState, type FormEvent } from 'react'
import { toast } from 'sonner'
import { toRequestError } from '@/api/request-error'
import { FormField } from '@/components/form-field'
import { ErrorState, LoadingState } from '@/components/states'
import { Button } from '@/components/ui/button'
import { Checkbox } from '@/components/ui/checkbox'
import { Dialog, DialogClose, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from '@/components/ui/dialog'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { Textarea } from '@/components/ui/textarea'
import { ServerError } from '@/features/incidents/new-incident-page'
import { useCurrentUser, useSession } from '@/features/session/session-context'
import { logDebug } from '@/lib/logger'
import {
  createKnowledgeBase,
  deleteKnowledgeBase,
  fetchKnowledgeBase,
  knowledgeKeys,
  updateKnowledgeBase,
  type KnowledgeBase,
  type KnowledgeBaseSettings,
} from './knowledge-api'
import { documentCountLabel } from './knowledge-labels'
import { useKnowledgeChange } from './use-knowledge'

export const MAX_NAME_LENGTH = 100
export const MAX_DESCRIPTION_LENGTH = 2_000

const settingsOf = (knowledgeBase?: KnowledgeBase): KnowledgeBaseSettings => ({
  name: knowledgeBase?.name ?? '',
  description: knowledgeBase?.description ?? '',
  enabled: knowledgeBase?.enabled ?? true,
})

/** Creates a base, or edits the given one from the revision the dialog opened with. */
export function KnowledgeBaseSettingsDialog({
  projectId,
  knowledgeBase,
  onSaved,
  onClose,
}: {
  projectId: string
  /** The base to edit. Leave it out to create one. */
  knowledgeBase?: KnowledgeBase
  onSaved: (knowledgeBase: KnowledgeBase) => void
  onClose: () => void
}) {
  const session = useSession()
  const [edited, setEdited] = useState(knowledgeBase)
  const [settings, setSettings] = useState(() => settingsOf(knowledgeBase))
  const [errors, setErrors] = useState<{ name?: string; description?: string }>({})
  const save = useKnowledgeChange(
    projectId,
    (next: KnowledgeBaseSettings) =>
      edited ? updateKnowledgeBase(session, projectId, edited, next) : createKnowledgeBase(session, projectId, next),
    (saved) => {
      toast.success(edited ? 'Knowledge base updated' : `${saved.name} was created`)
      onSaved(saved)
      onClose()
    },
  )
  const reload = useMutation({
    mutationFn: () => fetchKnowledgeBase(session, projectId, edited!.id),
    onSuccess: (latest) => {
      setEdited(latest)
      setSettings(settingsOf(latest))
      setErrors({})
      save.reset()
    },
  })
  const cause = reload.error ?? save.error
  const failure = cause ? toRequestError(cause) : null

  function submit(event: FormEvent) {
    event.preventDefault()
    const name = settings.name.trim()
    const found: typeof errors = {}
    if (name === '') found.name = 'Enter a name.'
    else if (name.length > MAX_NAME_LENGTH) found.name = `Use ${MAX_NAME_LENGTH} characters or fewer.`
    if (settings.description.trim().length > MAX_DESCRIPTION_LENGTH) {
      found.description = `Use ${MAX_DESCRIPTION_LENGTH} characters or fewer.`
    }
    setErrors(found)
    if (Object.keys(found).length > 0) return

    logDebug('user.action', {
      action: edited ? 'update-knowledge-base' : 'create-knowledge-base',
      projectId,
      knowledgeBaseId: edited?.id,
    })
    save.mutate(settings)
  }

  return (
    <Dialog open onOpenChange={(open) => !open && onClose()}>
      <DialogContent>
        <DialogHeader>
          <DialogTitle>{edited ? 'Edit knowledge base' : 'New knowledge base'}</DialogTitle>
          <DialogDescription>
            {edited ? 'Changes here leave its documents as they are.' : 'A named place for related documents in this project.'}
          </DialogDescription>
        </DialogHeader>
        <form noValidate onSubmit={submit} className="flex min-w-0 flex-col gap-4">
          <FormField label="Name" error={errors.name}>
            <Input value={settings.name} onChange={(event) => setSettings({ ...settings, name: event.target.value })} />
          </FormField>
          <FormField label="Description" hint="Optional" error={errors.description}>
            <Textarea
              rows={3}
              value={settings.description}
              onChange={(event) => setSettings({ ...settings, description: event.target.value })}
            />
          </FormField>
          <Label className="flex items-center gap-2">
            <Checkbox
              checked={settings.enabled}
              onChange={(event) => setSettings({ ...settings, enabled: event.target.checked })}
            />
            AI Retrieval
          </Label>
          {failure && (
            <div role="alert" className="flex flex-col items-start gap-2 text-sm [overflow-wrap:anywhere] text-destructive">
              <ServerError message={failure.message} requestId={failure.requestId} />
              {failure.apiError?.code === 'KNOWLEDGE_BASE_REVISION_CONFLICT' && (
                <Button type="button" variant="outline" size="sm" disabled={reload.isPending} onClick={() => reload.mutate()}>
                  Discard my changes and reload
                </Button>
              )}
            </div>
          )}
          <DialogFooter>
            <DialogClose asChild>
              <Button type="button" variant="outline">
                Cancel
              </Button>
            </DialogClose>
            <Button type="submit" disabled={save.isPending || reload.isPending}>
              {save.isPending ? 'Saving…' : 'Save'}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}

/** Deletes a base after showing how many documents go with it, counted when the dialog opens. */
export function DeleteKnowledgeBaseDialog({
  projectId,
  knowledgeBase,
  onDeleted,
  onClose,
}: {
  projectId: string
  knowledgeBase: KnowledgeBase
  onDeleted: () => void
  onClose: () => void
}) {
  const session = useSession()
  const user = useCurrentUser()
  const latest = useQuery({
    queryKey: [...knowledgeKeys.knowledgeBases(user.id, projectId), knowledgeBase.id],
    queryFn: ({ signal }) => fetchKnowledgeBase(session, projectId, knowledgeBase.id, signal),
    gcTime: 0,
  })
  const remove = useKnowledgeChange(
    projectId,
    () => deleteKnowledgeBase(session, projectId, knowledgeBase.id),
    () => {
      toast.success(`${knowledgeBase.name} was deleted`)
      onDeleted()
      onClose()
    },
  )
  const failure = remove.error ? toRequestError(remove.error) : null

  return (
    <Dialog open onOpenChange={(open) => !open && onClose()}>
      <DialogContent>
        <DialogHeader>
          <DialogTitle>Delete this knowledge base?</DialogTitle>
          <DialogDescription className="[overflow-wrap:anywhere]">
            {knowledgeBase.name} and everything in it will be deleted. You cannot undo this.
          </DialogDescription>
        </DialogHeader>
        {latest.status === 'pending' && <LoadingState label="Counting its documents…" />}
        {latest.status === 'error' && (
          <ErrorState error={toRequestError(latest.error)} onRetry={() => void latest.refetch()} />
        )}
        {latest.status === 'success' && (
          <p className="text-sm font-medium">{documentCountLabel(latest.data.documentCount)} will be deleted.</p>
        )}
        {failure && (
          <div role="alert" className="text-sm [overflow-wrap:anywhere] text-destructive">
            <ServerError message={failure.message} requestId={failure.requestId} />
          </div>
        )}
        <DialogFooter>
          <DialogClose asChild>
            <Button variant="outline">Cancel</Button>
          </DialogClose>
          <Button
            variant="destructive"
            disabled={latest.status !== 'success' || latest.isFetching || remove.isPending}
            onClick={() => {
              logDebug('user.action', { action: 'delete-knowledge-base', projectId, knowledgeBaseId: knowledgeBase.id })
              remove.mutate()
            }}
          >
            Delete
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  )
}
