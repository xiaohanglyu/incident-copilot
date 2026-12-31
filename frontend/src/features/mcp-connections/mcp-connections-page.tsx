import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Plus } from 'lucide-react'
import { useState } from 'react'
import { Link, useNavigate, useParams, useSearchParams } from 'react-router'
import { toast } from 'sonner'
import { DEFAULT_PAGE_SIZE } from '@/api/pagination'
import { listQueryOptions } from '@/api/queries'
import { toRequestError } from '@/api/request-error'
import { FormField } from '@/components/form-field'
import { PaginationControls } from '@/components/pagination-controls'
import { QueryStates } from '@/components/query-states'
import { Button } from '@/components/ui/button'
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from '@/components/ui/dialog'
import { NativeSelect } from '@/components/ui/native-select'
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from '@/components/ui/table'
import { AccessDenied, RequirePermission } from '@/features/access/access-denied'
import { errorCode } from '@/features/access/error-messages'
import { useRefreshGrants } from '@/features/access/use-access'
import type { McpTemplate } from '@/features/mcp-templates/mcp-template-api'
import { ChangeError } from '@/features/mcp-templates/mcp-template-parts'
import { useCurrentUser, useSession } from '@/features/session/session-context'
import { logDebug } from '@/lib/logger'
import {
  createMcpConnection,
  fetchCreateOptions,
  mcpConnectionKeys,
  mcpConnectionList,
  type McpConnectionInput,
} from './mcp-connection-api'
import { McpConnectionForm, type McpConnectionFormSource } from './mcp-connection-form'
import { ConnectionStatusBadge, TestResultBadge } from './mcp-connection-parts'

/** Project → MCP Servers: the project's own connections. */
export function McpConnectionsPage() {
  const projectId = useParams().projectId!
  return (
    <RequirePermission permission="MANAGE_MCP_CONNECTIONS" projectId={projectId}>
      <McpConnections projectId={projectId} />
    </RequirePermission>
  )
}

function McpConnections({ projectId }: { projectId: string }) {
  const session = useSession()
  const me = useCurrentUser()
  const [searchParams, setSearchParams] = useSearchParams()
  const [isCreating, setCreating] = useState(false)
  const page = Math.max(Number.parseInt(searchParams.get('page') ?? '0', 10) || 0, 0)
  const connections = useQuery(
    listQueryOptions(session, mcpConnectionList(me.id, projectId), { page, size: DEFAULT_PAGE_SIZE }),
  )

  if (connections.status === 'error' && toRequestError(connections.error).kind === 'forbidden') return <AccessDenied />

  return (
    <div className="flex min-w-0 flex-col gap-4">
      <h2 className="text-xl font-semibold">MCP Servers</h2>
      <p className="text-sm text-muted-foreground">
        This project's connections to MCP servers. Each one has its own URL and credentials.
      </p>
      <div>
        <Button onClick={() => setCreating(true)}>
          <Plus aria-hidden="true" />
          Add connection
        </Button>
      </div>
      {isCreating && <CreateConnectionDialog projectId={projectId} onClose={() => setCreating(false)} />}
      <QueryStates
        query={connections}
        isEmpty={(data) => data.totalElements === 0}
        emptyTitle="No MCP connections yet"
        loadingLabel="Loading MCP connections…"
      >
        {(data) => (
          <>
            <Table aria-label="MCP connections">
              <TableHeader>
                <TableRow>
                  <TableHead>Name</TableHead>
                  <TableHead>Template</TableHead>
                  <TableHead>Version</TableHead>
                  <TableHead>Status</TableHead>
                  <TableHead>Last test</TableHead>
                </TableRow>
              </TableHeader>
              <TableBody>
                {data.content.map((connection) => (
                  <TableRow key={connection.id}>
                    <TableCell className="min-w-48 whitespace-normal [overflow-wrap:anywhere]">
                      <Link
                        className="font-medium text-primary underline-offset-4 hover:underline"
                        to={`/projects/${projectId}/mcp-servers/${connection.id}`}
                      >
                        {connection.name}
                      </Link>
                    </TableCell>
                    <TableCell className="min-w-32 whitespace-normal [overflow-wrap:anywhere]">{connection.templateName}</TableCell>
                    <TableCell>
                      {connection.templateVersionNumber}
                      {connection.availableVersionNumber !== null && (
                        <div className="text-muted-foreground">Version {connection.availableVersionNumber} available</div>
                      )}
                    </TableCell>
                    <TableCell>
                      <ConnectionStatusBadge enabled={connection.enabled} />
                    </TableCell>
                    <TableCell className="min-w-40 whitespace-normal">
                      <TestResultBadge result={connection.testResult} />
                      {connection.testResult === 'FAILED' && (
                        <div className="text-muted-foreground">{connection.testFailureDescription}</div>
                      )}
                    </TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
            <PaginationControls
              page={page}
              totalPages={data.totalPages}
              onPageChange={(next) => setSearchParams(next === 0 ? {} : { page: String(next) })}
            />
          </>
        )}
      </QueryStates>
    </div>
  )
}

/**
 * A new connection starts from the template's URL and header defaults, without credentials. It suggests the
 * template's name unless a connection already uses it. Names are unique without regard to case.
 */
function sourceOf({ name, latestVersion }: McpTemplate, usedNames: string[]): McpConnectionFormSource {
  const isNameUsed = usedNames.some((usedName) => usedName.toLowerCase() === name.toLowerCase())
  return {
    name: isNameUsed ? '' : name,
    description: null,
    url: latestVersion.defaultUrl,
    authenticationType: latestVersion.authenticationType,
    apiKeyHeaderName: null,
    headers: latestVersion.headers.map(({ defaultValue, ...header }) => ({ ...header, value: defaultValue, hasStoredValue: false })),
    hasStoredCredentials: false,
  }
}

function CreateConnectionDialog({ projectId, onClose }: { projectId: string; onClose: () => void }) {
  const session = useSession()
  const me = useCurrentUser()
  const queryClient = useQueryClient()
  const refreshGrants = useRefreshGrants()
  const navigate = useNavigate()
  const [templateId, setTemplateId] = useState('')
  const createOptions = useQuery({
    queryKey: mcpConnectionKeys.createOptions(me.id, projectId),
    queryFn: ({ signal }) => fetchCreateOptions(session, projectId, signal),
    // Read again each time the dialog opens, and never while something is being typed.
    gcTime: 0,
    refetchOnReconnect: false,
  })
  const template = createOptions.data?.templates.find((candidate) => candidate.id === templateId)
  const create = useMutation({
    mutationFn: ({ from, input }: { from: McpTemplate; input: McpConnectionInput }) =>
      createMcpConnection(
        session,
        projectId,
        { templateId: from.id, templateVersionNumber: from.latestVersion.versionNumber },
        input,
      ),
    retry: false,
    onSuccess: async (connection) => {
      toast.success(`Created ${connection.name}`)
      queryClient.setQueryData(mcpConnectionKeys.details(me.id, projectId, connection.id), connection)
      void queryClient.invalidateQueries({ queryKey: mcpConnectionKeys.lists(me.id, projectId) })
      await navigate(`/projects/${projectId}/mcp-servers/${connection.id}`)
    },
    onError: (error) => {
      if (toRequestError(error).kind === 'forbidden') void refreshGrants()
    },
  })
  const cancel = (
    <Button variant="outline" disabled={create.isPending} onClick={onClose}>
      Cancel
    </Button>
  )

  return (
    // A request already sent keeps the dialog open, so its outcome is always shown.
    <Dialog open onOpenChange={(open) => !open && !create.isPending && onClose()}>
      <DialogContent>
        <DialogHeader>
          <DialogTitle>Add an MCP connection</DialogTitle>
          <DialogDescription>It starts disabled. Test it, then enable it.</DialogDescription>
        </DialogHeader>
        <QueryStates
          query={createOptions}
          isEmpty={({ templates }) => templates.length === 0}
          emptyTitle="No MCP templates are enabled"
          loadingLabel="Loading MCP templates…"
        >
          {({ templates }) => (
            <FormField label="Template">
              <NativeSelect
                value={template ? templateId : ''}
                disabled={create.isPending}
                onChange={(event) => {
                  create.reset()
                  setTemplateId(event.target.value)
                }}
              >
                <option value="">Choose a template</option>
                {templates.map(({ id, name, latestVersion }) => (
                  <option key={id} value={id}>
                    {name} (version {latestVersion.versionNumber})
                  </option>
                ))}
              </NativeSelect>
            </FormField>
          )}
        </QueryStates>
        {template ? (
          <McpConnectionForm
            key={`${template.id} ${template.latestVersion.versionNumber}`}
            source={sourceOf(template, createOptions.data?.usedNames ?? [])}
            serverError={
              create.isError && (
                <ChangeError error={create.error}>
                  {errorCode(create.error) === 'MCP_TEMPLATE_VERSION_UNAVAILABLE' && (
                    <Button
                      variant="outline"
                      size="sm"
                      disabled={createOptions.isFetching}
                      onClick={() => {
                        logDebug('user.action', { action: 'reload-available-mcp-templates', projectId })
                        void createOptions.refetch().then(() => create.reset())
                      }}
                    >
                      Discard my changes and load the available version
                    </Button>
                  )}
                </ChangeError>
              )
            }
            onSubmit={(input) => {
              if (create.isPending) return
              logDebug('user.action', { action: 'create-mcp-connection', projectId, templateId: template.id })
              create.mutate({ from: template, input })
            }}
            actions={
              <DialogFooter>
                {cancel}
                <Button type="submit" disabled={create.isPending || createOptions.isFetching}>
                  Create
                </Button>
              </DialogFooter>
            }
          />
        ) : (
          <DialogFooter>{cancel}</DialogFooter>
        )}
      </DialogContent>
    </Dialog>
  )
}
