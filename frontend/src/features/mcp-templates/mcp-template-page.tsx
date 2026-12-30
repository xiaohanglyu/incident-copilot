import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Fragment, useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router'
import { toast } from 'sonner'
import { DEFAULT_PAGE_SIZE } from '@/api/pagination'
import { listQueryOptions } from '@/api/queries'
import { toRequestError } from '@/api/request-error'
import { PaginationControls } from '@/components/pagination-controls'
import { QueryStates } from '@/components/query-states'
import { ErrorState, LoadingState } from '@/components/states'
import { Button } from '@/components/ui/button'
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from '@/components/ui/dialog'
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from '@/components/ui/table'
import { AccessDenied, RequirePermission } from '@/features/access/access-denied'
import { errorCode } from '@/features/access/error-messages'
import { useRefreshGrants } from '@/features/access/use-access'
import { useCurrentUser, useSession } from '@/features/session/session-context'
import { formatTime } from '@/features/users/user-api'
import { logDebug } from '@/lib/logger'
import {
  changeMcpTemplateEnabled,
  deleteMcpTemplate,
  fetchMcpTemplate,
  mcpTemplateKeys,
  mcpTemplateVersionList,
  saveMcpTemplate,
  type McpTemplate,
  type McpTemplateInput,
  type McpTemplateVersion,
} from './mcp-template-api'
import { McpTemplateForm } from './mcp-template-form'
import { ChangeError, TemplateStatusBadge, VersionSettings } from './mcp-template-parts'

export function McpTemplatePage() {
  const templateId = useParams().templateId!
  return (
    <RequirePermission permission="MANAGE_TOOL_INTEGRATIONS">
      <TemplateView key={templateId} templateId={templateId} />
    </RequirePermission>
  )
}

type OpenDialog = 'edit' | 'enabled' | 'delete' | null

function TemplateView({ templateId }: { templateId: string }) {
  const session = useSession()
  const me = useCurrentUser()
  const [openDialog, setOpenDialog] = useState<OpenDialog>(null)
  const template = useQuery({
    queryKey: mcpTemplateKeys.details(me.id, templateId),
    queryFn: ({ signal }) => fetchMcpTemplate(session, templateId, signal),
  })

  if (template.status === 'pending') return <LoadingState label="Loading MCP template…" />
  if (template.status === 'error') {
    const error = toRequestError(template.error)
    if (error.kind === 'forbidden') return <AccessDenied />
    if (error.status === 404) {
      return (
        <div className="flex flex-col gap-4">
          <BackToTemplates />
          <ErrorState title="MCP template not found" error={error} />
        </div>
      )
    }
    return <ErrorState error={error} onRetry={error.isRetryable ? () => void template.refetch() : undefined} />
  }

  const { name, enabled, latestVersion } = template.data
  const close = () => setOpenDialog(null)
  return (
    <div className="flex max-w-4xl min-w-0 flex-col gap-6">
      <BackToTemplates />
      <section aria-label="Current settings" className="flex min-w-0 flex-col gap-4 rounded-lg border bg-white p-4">
        <div className="flex flex-wrap items-center gap-3">
          <h2 className="min-w-0 text-xl font-semibold [overflow-wrap:anywhere]">{name}</h2>
          <TemplateStatusBadge enabled={enabled} />
          <span className="text-sm text-muted-foreground">Version {latestVersion.versionNumber}</span>
        </div>
        <VersionSettings version={latestVersion} />
        <div className="flex flex-wrap gap-2">
          <Button onClick={() => setOpenDialog('edit')}>Edit</Button>
          <Button variant="outline" onClick={() => setOpenDialog('enabled')}>
            {enabled ? 'Disable' : 'Enable'}
          </Button>
          <Button variant="destructive" onClick={() => setOpenDialog('delete')}>
            Delete
          </Button>
        </div>
      </section>
      <VersionHistory templateId={templateId} latestVersionNumber={latestVersion.versionNumber} />
      {openDialog === 'edit' && <EditTemplateDialog template={template.data} onClose={close} />}
      {openDialog === 'enabled' && <ChangeEnabledDialog template={template.data} onClose={close} />}
      {openDialog === 'delete' && <DeleteTemplateDialog template={template.data} onClose={close} />}
    </div>
  )
}

function BackToTemplates() {
  return (
    <Link to="/admin/mcp-templates" className="self-start text-sm text-primary underline-offset-4 hover:underline">
      Back to MCP templates
    </Link>
  )
}

/** Every saved version, newest first. None of them can be changed. */
function VersionHistory({ templateId, latestVersionNumber }: { templateId: string; latestVersionNumber: number }) {
  const session = useSession()
  const me = useCurrentUser()
  const [page, setPage] = useState(0)
  const [openVersion, setOpenVersion] = useState<number | null>(null)
  const versions = useQuery({
    ...listQueryOptions(session, mcpTemplateVersionList(me.id, templateId), { page, size: DEFAULT_PAGE_SIZE }),
    placeholderData: keepPreviousData,
  })

  return (
    <section aria-labelledby="version-history" className="flex min-w-0 flex-col gap-3">
      <h3 id="version-history" className="font-semibold">
        Version history
      </h3>
      <p className="text-sm text-muted-foreground">Saved versions are read-only. Saving an edit adds a new version.</p>
      <QueryStates
        query={versions}
        isEmpty={(data) => data.totalElements === 0}
        emptyTitle="No versions"
        loadingLabel="Loading versions…"
      >
        {(data) => (
          <>
            <Table aria-label="Version history">
              <TableHeader>
                <TableRow>
                  <TableHead>Version</TableHead>
                  <TableHead>Saved by</TableHead>
                  <TableHead>Saved</TableHead>
                  <TableHead>
                    <span className="sr-only">Details</span>
                  </TableHead>
                </TableRow>
              </TableHeader>
              <TableBody>
                {data.content.map((version) => {
                  const isOpen = openVersion === version.versionNumber
                  const detailsId = `version-details-${version.versionNumber}`
                  return (
                    <Fragment key={version.versionNumber}>
                      <TableRow>
                        <TableCell>
                          {version.versionNumber}
                          {version.versionNumber === latestVersionNumber && ' (latest)'}
                        </TableCell>
                        <TableCell>{authorLabel(version)}</TableCell>
                        <TableCell>{formatTime(version.createdAt)}</TableCell>
                        <TableCell>
                          <Button
                            variant="outline"
                            size="sm"
                            aria-expanded={isOpen}
                            aria-controls={isOpen ? detailsId : undefined}
                            aria-label={`${isOpen ? 'Hide' : 'Show'} settings of version ${version.versionNumber}`}
                            onClick={() => setOpenVersion(isOpen ? null : version.versionNumber)}
                          >
                            {isOpen ? 'Hide settings' : 'Settings'}
                          </Button>
                        </TableCell>
                      </TableRow>
                      {isOpen && (
                        <TableRow id={detailsId}>
                          <TableCell colSpan={4} className="bg-slate-50 whitespace-normal">
                            <section aria-label={`Settings of version ${version.versionNumber}`}>
                              <VersionSettings version={version} />
                            </section>
                          </TableCell>
                        </TableRow>
                      )}
                    </Fragment>
                  )
                })}
              </TableBody>
            </Table>
            <PaginationControls page={page} totalPages={data.totalPages} onPageChange={setPage} />
          </>
        )}
      </QueryStates>
    </section>
  )
}

/** A version without an author came with the application. */
function authorLabel({ createdBy }: McpTemplateVersion) {
  if (!createdBy) return 'System'
  return createdBy.displayName?.trim() || createdBy.id
}

/** Puts the template the backend returned on the page and refreshes the lists around it. */
function useTemplateChange<T>(template: McpTemplate, change: (value: T) => Promise<McpTemplate>, onDone: (changed: McpTemplate) => void) {
  const queryClient = useQueryClient()
  const me = useCurrentUser()
  const refreshGrants = useRefreshGrants()
  return useMutation({
    mutationFn: change,
    retry: false,
    onSuccess: async (changed) => {
      const detailsKey = mcpTemplateKeys.details(me.id, template.id)
      // A read that started before the change must not put the old template back.
      await queryClient.cancelQueries({ queryKey: detailsKey })
      queryClient.setQueryData(detailsKey, changed)
      onDone(changed)
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: mcpTemplateKeys.versions(me.id, template.id) }),
        queryClient.invalidateQueries({ queryKey: mcpTemplateKeys.lists(me.id) }),
      ])
    },
    onError: (error) => {
      if (toRequestError(error).kind === 'forbidden') void refreshGrants()
    },
  })
}

function EditTemplateDialog({ template, onClose }: { template: McpTemplate; onClose: () => void }) {
  const session = useSession()
  const me = useCurrentUser()
  const queryClient = useQueryClient()
  // The version the form was filled from. A refresh of the page must not move it, or a
  // save could overwrite a version the admin never saw.
  const [edited, setEdited] = useState(template)
  const save = useTemplateChange(
    template,
    (input: McpTemplateInput) => saveMcpTemplate(session, template.id, edited.latestVersion.versionNumber, input),
    (saved) => {
      toast.success(`Saved version ${saved.latestVersion.versionNumber}`)
      onClose()
    },
  )
  const reload = useMutation({
    mutationFn: () => fetchMcpTemplate(session, template.id),
    retry: false,
    onSuccess: async (latest) => {
      const detailsKey = mcpTemplateKeys.details(me.id, template.id)
      // A read that started before this one must not put an older template back.
      await queryClient.cancelQueries({ queryKey: detailsKey })
      queryClient.setQueryData(detailsKey, latest)
      void queryClient.invalidateQueries({ queryKey: mcpTemplateKeys.versions(me.id, template.id) })
      save.reset()
      setEdited(latest)
    },
  })
  const isConflict = errorCode(save.error) === 'MCP_TEMPLATE_VERSION_CONFLICT'

  return (
    <Dialog open onOpenChange={(open) => !open && !save.isPending && onClose()}>
      <DialogContent>
        <DialogHeader>
          <DialogTitle>Edit {edited.name}</DialogTitle>
          <DialogDescription>
            Saving adds version {edited.latestVersion.versionNumber + 1}. Existing connections keep the version they use.
          </DialogDescription>
        </DialogHeader>
        <McpTemplateForm
          key={edited.latestVersion.versionNumber}
          template={edited}
          serverError={
            <>
              {save.isError && (
                <ChangeError error={save.error}>
                  {isConflict && (
                    <Button
                      variant="outline"
                      size="sm"
                      disabled={reload.isPending}
                      onClick={() => {
                        logDebug('user.action', { action: 'reload-mcp-template', templateId: template.id })
                        reload.mutate()
                      }}
                    >
                      Discard my changes and load the latest version
                    </Button>
                  )}
                </ChangeError>
              )}
              {reload.isError && <ChangeError error={reload.error} />}
            </>
          }
          onSubmit={(input) => {
            if (save.isPending) return
            logDebug('user.action', { action: 'save-mcp-template', templateId: template.id })
            save.mutate(input)
          }}
          actions={
            <DialogFooter>
              <Button variant="outline" disabled={save.isPending} onClick={onClose}>
                Cancel
              </Button>
              <Button type="submit" disabled={save.isPending || reload.isPending}>
                Save new version
              </Button>
            </DialogFooter>
          }
        />
      </DialogContent>
    </Dialog>
  )
}

function ChangeEnabledDialog({ template, onClose }: { template: McpTemplate; onClose: () => void }) {
  const session = useSession()
  // What the admin was asked to confirm, even if the template changes behind the dialog.
  const [enabled] = useState(!template.enabled)
  const verb = enabled ? 'Enable' : 'Disable'
  const change = useTemplateChange(
    template,
    () => changeMcpTemplateEnabled(session, template.id, enabled),
    (changed) => {
      toast.success(`${changed.name} is ${changed.enabled ? 'enabled' : 'disabled'}`)
      onClose()
    },
  )
  return (
    <ConfirmDialog
      title={`${verb} ${template.name}?`}
      description={
        enabled
          ? 'Projects can choose its latest version for new connections and upgrades.'
          : 'Projects can no longer choose it for new connections or upgrades. Existing connections keep working.'
      }
      verb={verb}
      isDestructive={!enabled}
      isPending={change.isPending}
      error={change.error}
      onConfirm={() => {
        logDebug('user.action', { action: 'change-mcp-template-enabled', templateId: template.id, enabled })
        change.mutate(undefined)
      }}
      onClose={onClose}
    />
  )
}

function DeleteTemplateDialog({ template, onClose }: { template: McpTemplate; onClose: () => void }) {
  const session = useSession()
  const me = useCurrentUser()
  const queryClient = useQueryClient()
  const refreshGrants = useRefreshGrants()
  const navigate = useNavigate()
  const remove = useMutation({
    mutationFn: () => deleteMcpTemplate(session, template.id),
    retry: false,
    onSuccess: async () => {
      toast.success(`Deleted ${template.name}`)
      void queryClient.invalidateQueries({ queryKey: mcpTemplateKeys.lists(me.id) })
      await navigate('/admin/mcp-templates', { replace: true })
      queryClient.removeQueries({ queryKey: mcpTemplateKeys.template(me.id, template.id) })
    },
    onError: (error) => {
      if (toRequestError(error).kind === 'forbidden') void refreshGrants()
    },
  })
  return (
    <ConfirmDialog
      title={`Delete ${template.name}?`}
      description="It disappears from this page and cannot be restored. Existing connections keep working."
      verb="Delete"
      isDestructive
      isPending={remove.isPending}
      error={remove.error}
      onConfirm={() => {
        logDebug('user.action', { action: 'delete-mcp-template', templateId: template.id })
        remove.mutate()
      }}
      onClose={onClose}
    />
  )
}

function ConfirmDialog({
  title,
  description,
  verb,
  isDestructive,
  isPending,
  error,
  onConfirm,
  onClose,
}: {
  title: string
  description: string
  verb: string
  isDestructive: boolean
  isPending: boolean
  error: unknown
  onConfirm: () => void
  onClose: () => void
}) {
  return (
    <Dialog open onOpenChange={(open) => !open && !isPending && onClose()}>
      <DialogContent>
        <DialogHeader>
          <DialogTitle className="[overflow-wrap:anywhere]">{title}</DialogTitle>
          <DialogDescription>{description}</DialogDescription>
        </DialogHeader>
        {error !== null && <ChangeError error={error} />}
        <DialogFooter>
          <Button variant="outline" disabled={isPending} onClick={onClose}>
            Cancel
          </Button>
          <Button variant={isDestructive ? 'destructive' : 'default'} disabled={isPending} onClick={onConfirm}>
            {verb}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  )
}
