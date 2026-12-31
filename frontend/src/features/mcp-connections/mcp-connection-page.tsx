import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router'
import { toast } from 'sonner'
import { toRequestError } from '@/api/request-error'
import { ErrorState, LoadingState } from '@/components/states'
import { Button } from '@/components/ui/button'
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from '@/components/ui/dialog'
import { AccessDenied, RequirePermission } from '@/features/access/access-denied'
import { errorCode } from '@/features/access/error-messages'
import { useRefreshGrants } from '@/features/access/use-access'
import { authenticationLabel } from '@/features/mcp-templates/mcp-template-api'
import { ChangeError, ConfirmDialog } from '@/features/mcp-templates/mcp-template-parts'
import { useCurrentUser, useSession } from '@/features/session/session-context'
import { formatTime } from '@/features/users/user-api'
import { logDebug } from '@/lib/logger'
import {
  changeMcpConnectionEnabled,
  deleteMcpConnection,
  fetchMcpConnection,
  fetchUpgradeProposal,
  mcpConnectionKeys,
  saveMcpConnection,
  testMcpConnection,
  upgradeMcpConnection,
  type McpConnection,
  type McpConnectionInput,
  type McpUpgradeProposal,
} from './mcp-connection-api'
import { McpConnectionForm, type McpConnectionFormSource } from './mcp-connection-form'
import { ConnectionStatusBadge, TestResultBadge } from './mcp-connection-parts'

/** The backend refused because what this page shows is out of date. */
const STALE_CODES = [
  'MCP_CONNECTION_VERSION_CONFLICT',
  'MCP_CONNECTION_SETTINGS_CHANGED',
  'MCP_CONNECTION_NOT_TESTED',
  'MCP_TEMPLATE_VERSION_UNAVAILABLE',
]

const isStale = (error: unknown) => STALE_CODES.includes(errorCode(error) ?? '')

export function McpConnectionPage() {
  const { projectId, connectionId } = useParams()
  return (
    <RequirePermission permission="MANAGE_MCP_CONNECTIONS" projectId={projectId!}>
      <ConnectionView key={connectionId} projectId={projectId!} connectionId={connectionId!} />
    </RequirePermission>
  )
}

type OpenDialog = 'edit' | 'enabled' | 'upgrade' | 'delete' | null

function ConnectionView({ projectId, connectionId }: { projectId: string; connectionId: string }) {
  const session = useSession()
  const me = useCurrentUser()
  const [openDialog, setOpenDialog] = useState<OpenDialog>(null)
  const connection = useQuery({
    queryKey: mcpConnectionKeys.details(me.id, projectId, connectionId),
    queryFn: ({ signal }) => fetchMcpConnection(session, projectId, connectionId, signal),
  })

  if (connection.status === 'pending') return <LoadingState label="Loading MCP connection…" />

  if (connection.status === 'error') {
    const error = toRequestError(connection.error)

    if (error.kind === 'forbidden') return <AccessDenied />

    if (error.status === 404) {
      return (
        <div className="flex flex-col gap-4">
          <BackToConnections projectId={projectId} />
          <ErrorState title="MCP connection not found" error={error} />
        </div>
      )
    }
    return <ErrorState error={error} onRetry={error.isRetryable ? () => void connection.refetch() : undefined} />
  }

  const close = () => setOpenDialog(null)
  const dialog = { projectId, connection: connection.data, onClose: close }
  return (
    <div className="flex max-w-4xl min-w-0 flex-col gap-6">
      <BackToConnections projectId={projectId} />
      <ConnectionSettings projectId={projectId} connection={connection.data} onOpenDialog={setOpenDialog} />
      {openDialog === 'edit' && <EditConnectionDialog {...dialog} />}
      {openDialog === 'enabled' && <ChangeEnabledDialog {...dialog} />}
      {openDialog === 'upgrade' && <UpgradeConnectionDialog {...dialog} />}
      {openDialog === 'delete' && <DeleteConnectionDialog {...dialog} />}
    </div>
  )
}

function BackToConnections({ projectId }: { projectId: string }) {
  return (
    <Link
      to={`/projects/${projectId}/mcp-servers`}
      className="self-start text-sm text-primary underline-offset-4 hover:underline"
    >
      Back to MCP servers
    </Link>
  )
}

function ConnectionSettings({
  projectId,
  connection,
  onOpenDialog,
}: {
  projectId: string
  connection: McpConnection
  onOpenDialog: (dialog: OpenDialog) => void
}) {
  const session = useSession()
  const { enabled, testResult, availableVersionNumber } = connection
  const test = useConnectionChange(
    projectId,
    connection.id,
    () => testMcpConnection(session, projectId, connection.id),
    (tested) => {
      if (tested.testResult === 'SUCCESS') toast.success('The test passed')
      else toast.error(tested.testFailureDescription ?? 'The test failed.')
    },
  )
  // Nothing else can change the connection from here while a test of it runs.
  const isTesting = test.isPending
  const canEnable = testResult === 'SUCCESS'

  return (
    <section aria-label="Current settings" className="flex min-w-0 flex-col gap-4 rounded-lg border bg-white p-4">
      <div className="flex flex-wrap items-center gap-3">
        <h2 className="min-w-0 text-xl font-semibold [overflow-wrap:anywhere]">{connection.name}</h2>
        <ConnectionStatusBadge enabled={enabled} />
        <TestResultBadge result={testResult} />
      </div>
      <dl className="grid min-w-0 gap-x-6 gap-y-2 text-sm sm:grid-cols-[auto_1fr]">
        <dt className="text-muted-foreground">Description</dt>
        <dd className="whitespace-pre-wrap [overflow-wrap:anywhere]">{connection.description ?? '—'}</dd>
        <dt className="text-muted-foreground">Template</dt>
        <dd className="[overflow-wrap:anywhere]">
          {connection.templateName}, version {connection.templateVersionNumber}
          {availableVersionNumber !== null && ` (version ${availableVersionNumber} available)`}
        </dd>
        <dt className="text-muted-foreground">Server URL</dt>
        <dd className="font-mono [overflow-wrap:anywhere]">{connection.url}</dd>
        <dt className="text-muted-foreground">Authentication</dt>
        <dd className="[overflow-wrap:anywhere]">
          {authenticationLabel(connection.authenticationType)}
          {connection.apiKeyHeaderName && ` in ${connection.apiKeyHeaderName}`}
        </dd>
        <dt className="text-muted-foreground">Headers</dt>
        <dd className="min-w-0">
          {connection.headers.length === 0 ? (
            'None'
          ) : (
            <ul className="flex flex-col gap-1">
              {connection.headers.map((header) => (
                <li key={header.name} className="[overflow-wrap:anywhere]">
                  <span className="font-mono">{header.name}</span>{' '}
                  <span className="text-muted-foreground">{header.isSecret ? 'secret' : header.value}</span>
                </li>
              ))}
            </ul>
          )}
        </dd>
        <dt className="text-muted-foreground">Last test</dt>
        <dd>
          {testResult === 'UNTESTED' && 'These settings have not been tested.'}
          {testResult === 'SUCCESS' && 'Passed'}
          {testResult === 'FAILED' && connection.testFailureDescription}
          {connection.testedAt && <span className="text-muted-foreground"> {formatTime(connection.testedAt)}</span>}
        </dd>
      </dl>
      {test.isError && <ChangeError error={test.error} />}
      <div className="flex flex-wrap gap-2">
        <Button
          disabled={isTesting}
          onClick={() => {
            logDebug('user.action', { action: 'test-mcp-connection', projectId, connectionId: connection.id })
            test.mutate(undefined)
          }}
        >
          {isTesting ? 'Testing…' : 'Test connection'}
        </Button>
        <Button
          variant="outline"
          disabled={isTesting || (!enabled && !canEnable)}
          aria-describedby={!enabled && !canEnable ? 'enable-hint' : undefined}
          onClick={() => onOpenDialog('enabled')}
        >
          {enabled ? 'Disable' : 'Enable'}
        </Button>
        {availableVersionNumber !== null && (
          <Button variant="outline" disabled={isTesting} onClick={() => onOpenDialog('upgrade')}>
            Upgrade to version {availableVersionNumber}
          </Button>
        )}
        <Button variant="outline" disabled={isTesting} onClick={() => onOpenDialog('edit')}>
          Edit
        </Button>
        <Button variant="destructive" disabled={isTesting} onClick={() => onOpenDialog('delete')}>
          Delete
        </Button>
      </div>
      {!enabled && !canEnable && (
        <p id="enable-hint" className="text-sm text-muted-foreground">
          Test the current settings successfully before you enable this connection.
        </p>
      )}
    </section>
  )
}

/** Puts the connection the backend returned on the page and refreshes the list behind it. */
function useConnectionChange<T>(
  projectId: string,
  connectionId: string,
  change: (value: T) => Promise<McpConnection>,
  onDone: (changed: McpConnection) => void,
) {
  const queryClient = useQueryClient()
  const me = useCurrentUser()
  const refreshGrants = useRefreshGrants()
  const detailsKey = mcpConnectionKeys.details(me.id, projectId, connectionId)
  return useMutation({
    mutationFn: change,
    retry: false,
    onSuccess: async (changed) => {
      // A read that started before the change must not put the old connection back.
      await queryClient.cancelQueries({ queryKey: detailsKey })
      queryClient.setQueryData<McpConnection>(detailsKey, (current) =>
        current && current.version > changed.version ? current : changed,
      )
      onDone(changed)
      await queryClient.invalidateQueries({ queryKey: mcpConnectionKeys.lists(me.id, projectId) })
    },
    onError: (error) => {
      if (toRequestError(error).kind === 'forbidden') void refreshGrants()

      if (isStale(error)) void queryClient.invalidateQueries({ queryKey: detailsKey })
    },
  })
}

type ConnectionDialogProps = { projectId: string; connection: McpConnection; onClose: () => void }

function sourceOfConnection(connection: McpConnection): McpConnectionFormSource {
  return {
    ...connection,
    headers: connection.headers.map((header) => ({ ...header, hasStoredValue: header.isSecret })),
    hasStoredCredentials: true,
  }
}

function sourceOfProposal(proposal: McpUpgradeProposal, { name, description }: McpConnection): McpConnectionFormSource {
  return { ...proposal, name, description, hasStoredCredentials: !proposal.isCredentialEntryRequired }
}

function EditConnectionDialog({ projectId, connection, onClose }: ConnectionDialogProps) {
  const session = useSession()
  const me = useCurrentUser()
  const queryClient = useQueryClient()
  // The version the form was filled from. A refresh of the page must not move it, or a
  // save could overwrite a change the user never saw.
  const [edited, setEdited] = useState(connection)
  const save = useConnectionChange(
    projectId,
    connection.id,
    (input: McpConnectionInput) => saveMcpConnection(session, projectId, connection.id, edited.version, input),
    (saved) => {
      toast.success(`Saved ${saved.name}`)
      onClose()
    },
  )
  const reload = useMutation({
    mutationFn: () => fetchMcpConnection(session, projectId, connection.id),
    retry: false,
    onSuccess: async (latest) => {
      const detailsKey = mcpConnectionKeys.details(me.id, projectId, connection.id)
      // A read that started before this one must not put an older connection back.
      await queryClient.cancelQueries({ queryKey: detailsKey })
      queryClient.setQueryData(detailsKey, latest)
      save.reset()
      setEdited(latest)
    },
  })

  return (
    <Dialog open onOpenChange={(open) => !open && !save.isPending && onClose()}>
      <DialogContent>
        <DialogHeader>
          <DialogTitle className="[overflow-wrap:anywhere]">Edit {edited.name}</DialogTitle>
          <DialogDescription>
            Changing the URL, credentials or headers disables the connection until the new settings pass a test and you enable
            it again.
          </DialogDescription>
        </DialogHeader>
        <McpConnectionForm
          key={edited.version}
          source={sourceOfConnection(edited)}
          serverError={
            <>
              {save.isError && (
                <ChangeError error={save.error}>
                  {errorCode(save.error) === 'MCP_CONNECTION_VERSION_CONFLICT' && (
                    <Button
                      variant="outline"
                      size="sm"
                      disabled={reload.isPending}
                      onClick={() => {
                        logDebug('user.action', { action: 'reload-mcp-connection', projectId, connectionId: connection.id })
                        reload.mutate()
                      }}
                    >
                      Discard my changes and load the latest settings
                    </Button>
                  )}
                </ChangeError>
              )}
              {reload.isError && <ChangeError error={reload.error} />}
            </>
          }
          onSubmit={(input) => {
            if (save.isPending) return
            logDebug('user.action', { action: 'save-mcp-connection', projectId, connectionId: connection.id })
            save.mutate(input)
          }}
          actions={
            <DialogFooter>
              <Button variant="outline" disabled={save.isPending} onClick={onClose}>
                Cancel
              </Button>
              <Button type="submit" disabled={save.isPending || reload.isPending}>
                Save
              </Button>
            </DialogFooter>
          }
        />
      </DialogContent>
    </Dialog>
  )
}

function UpgradeConnectionDialog({ projectId, connection, onClose }: ConnectionDialogProps) {
  const session = useSession()
  const me = useCurrentUser()
  const proposal = useQuery({
    queryKey: mcpConnectionKeys.upgrade(me.id, projectId, connection.id),
    queryFn: ({ signal }) => fetchUpgradeProposal(session, projectId, connection.id, signal),
    // Read again each time the dialog opens, and never while something is being typed.
    gcTime: 0,
    refetchOnReconnect: false,
  })
  const upgrade = useConnectionChange(
    projectId,
    connection.id,
    ({ reviewed, input }: { reviewed: McpUpgradeProposal; input: McpConnectionInput }) => {
      const { url, headers, apiKeyHeaderName, credentials } = input
      return upgradeMcpConnection(session, projectId, connection.id, reviewed, { url, headers, apiKeyHeaderName, credentials })
    },
    (upgraded) => {
      toast.success(`${upgraded.name} now uses version ${upgraded.templateVersionNumber}`)
      onClose()
    },
  )
  const cancel = (
    <Button variant="outline" disabled={upgrade.isPending} onClick={onClose}>
      Cancel
    </Button>
  )

  return (
    <Dialog open onOpenChange={(open) => !open && !upgrade.isPending && onClose()}>
      <DialogContent>
        <DialogHeader>
          <DialogTitle className="[overflow-wrap:anywhere]">Upgrade {connection.name}</DialogTitle>
          <DialogDescription>
            The settings below are tested first. If the test fails, the connection stays as it is.
          </DialogDescription>
        </DialogHeader>
        {proposal.status === 'pending' && <LoadingState label="Loading the available version…" />}
        {proposal.status === 'error' && <ChangeError error={proposal.error} />}
        {proposal.status === 'success' ? (
          <>
            <p className="text-sm whitespace-pre-wrap [overflow-wrap:anywhere]">
              Version {connection.templateVersionNumber} → {proposal.data.templateVersionNumber}
              {proposal.data.templateDescription && `: ${proposal.data.templateDescription}`}
            </p>
            <McpConnectionForm
              // Also new after a reload that returned the same versions, so no old draft survives it.
              key={proposal.dataUpdatedAt}
              isUpgrade
              source={sourceOfProposal(proposal.data, connection)}
              serverError={
                upgrade.isError && (
                  <ChangeError error={upgrade.error}>
                    {isStale(upgrade.error) && (
                      <Button
                        variant="outline"
                        size="sm"
                        disabled={proposal.isFetching}
                        onClick={() => {
                          logDebug('user.action', { action: 'reload-mcp-upgrade', projectId, connectionId: connection.id })
                          void proposal.refetch().then(() => upgrade.reset())
                        }}
                      >
                        Discard my changes and load the available version
                      </Button>
                    )}
                  </ChangeError>
                )
              }
              onSubmit={(input) => {
                if (upgrade.isPending) return
                logDebug('user.action', { action: 'upgrade-mcp-connection', projectId, connectionId: connection.id })
                upgrade.mutate({ reviewed: proposal.data, input })
              }}
              actions={
                <DialogFooter>
                  {cancel}
                  <Button type="submit" disabled={upgrade.isPending || proposal.isFetching}>
                    {upgrade.isPending ? 'Testing…' : 'Test and upgrade'}
                  </Button>
                </DialogFooter>
              }
            />
          </>
        ) : (
          <DialogFooter>{cancel}</DialogFooter>
        )}
      </DialogContent>
    </Dialog>
  )
}

function ChangeEnabledDialog({ projectId, connection, onClose }: ConnectionDialogProps) {
  const session = useSession()
  // What the user was asked to confirm, even if the connection changes behind the dialog.
  const [enabled] = useState(!connection.enabled)
  const verb = enabled ? 'Enable' : 'Disable'
  const change = useConnectionChange(
    projectId,
    connection.id,
    () => changeMcpConnectionEnabled(session, projectId, connection.id, enabled),
    (changed) => {
      toast.success(`${changed.name} is ${changed.enabled ? 'enabled' : 'disabled'}`)
      onClose()
    },
  )
  return (
    <ConfirmDialog
      title={`${verb} ${connection.name}?`}
      description={
        enabled
          ? 'The connection becomes available to this project.'
          : 'The connection is no longer available to this project. Its settings are kept.'
      }
      verb={verb}
      isDestructive={!enabled}
      isPending={change.isPending}
      error={change.error}
      onConfirm={() => {
        logDebug('user.action', { action: 'change-mcp-connection-enabled', projectId, connectionId: connection.id, enabled })
        change.mutate(undefined)
      }}
      onClose={onClose}
    />
  )
}

function DeleteConnectionDialog({ projectId, connection, onClose }: ConnectionDialogProps) {
  const session = useSession()
  const me = useCurrentUser()
  const queryClient = useQueryClient()
  const refreshGrants = useRefreshGrants()
  const navigate = useNavigate()
  const remove = useMutation({
    mutationFn: () => deleteMcpConnection(session, projectId, connection.id),
    retry: false,
    onSuccess: async () => {
      toast.success(`Deleted ${connection.name}`)
      void queryClient.invalidateQueries({ queryKey: mcpConnectionKeys.lists(me.id, projectId) })
      await navigate(`/projects/${projectId}/mcp-servers`, { replace: true })
      queryClient.removeQueries({ queryKey: mcpConnectionKeys.connection(me.id, projectId, connection.id) })
    },
    onError: (error) => {
      if (toRequestError(error).kind === 'forbidden') void refreshGrants()
    },
  })
  return (
    <ConfirmDialog
      title={`Delete ${connection.name}?`}
      description="Its credentials and secret headers are erased, and it cannot be restored. Other connections are not affected."
      verb="Delete"
      isDestructive
      isPending={remove.isPending}
      error={remove.error}
      onConfirm={() => {
        logDebug('user.action', { action: 'delete-mcp-connection', projectId, connectionId: connection.id })
        remove.mutate()
      }}
      onClose={onClose}
    />
  )
}
