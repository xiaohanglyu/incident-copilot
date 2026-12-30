import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Plus } from 'lucide-react'
import { useState } from 'react'
import { Link, useNavigate, useSearchParams } from 'react-router'
import { toast } from 'sonner'
import { DEFAULT_PAGE_SIZE } from '@/api/pagination'
import { listQueryOptions } from '@/api/queries'
import { toRequestError } from '@/api/request-error'
import { PaginationControls } from '@/components/pagination-controls'
import { QueryStates } from '@/components/query-states'
import { Button } from '@/components/ui/button'
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from '@/components/ui/dialog'
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from '@/components/ui/table'
import { AccessDenied, RequirePermission } from '@/features/access/access-denied'
import { useRefreshGrants } from '@/features/access/use-access'
import { useCurrentUser, useSession } from '@/features/session/session-context'
import { formatTime } from '@/features/users/user-api'
import { logDebug } from '@/lib/logger'
import { authenticationLabel, createMcpTemplate, mcpTemplateKeys, mcpTemplateList, type McpTemplateInput } from './mcp-template-api'
import { McpTemplateForm } from './mcp-template-form'
import { ChangeError, TemplateStatusBadge } from './mcp-template-parts'

/** Admin → MCP Templates: every template that has not been deleted. */
export function McpTemplatesPage() {
  return (
    <RequirePermission permission="MANAGE_TOOL_INTEGRATIONS">
      <McpTemplates />
    </RequirePermission>
  )
}

function McpTemplates() {
  const session = useSession()
  const me = useCurrentUser()
  const [searchParams, setSearchParams] = useSearchParams()
  const [isCreating, setCreating] = useState(false)
  const page = Math.max(Number.parseInt(searchParams.get('page') ?? '0', 10) || 0, 0)
  const templates = useQuery({
    ...listQueryOptions(session, mcpTemplateList(me.id), { page, size: DEFAULT_PAGE_SIZE }),
  })

  if (templates.status === 'error' && toRequestError(templates.error).kind === 'forbidden') return <AccessDenied />

  return (
    <div className="flex min-w-0 flex-col gap-4">
      <h2 className="text-xl font-semibold">MCP Templates</h2>
      <p className="text-sm text-muted-foreground">
        The connection settings projects start from when they add an MCP server. Templates never hold credentials.
      </p>
      <div>
        <Button onClick={() => setCreating(true)}>
          <Plus aria-hidden="true" />
          Create template
        </Button>
      </div>
      {isCreating && <CreateTemplateDialog onClose={() => setCreating(false)} />}
      <QueryStates
        query={templates}
        isEmpty={(data) => data.totalElements === 0}
        emptyTitle="No MCP templates yet"
        loadingLabel="Loading MCP templates…"
      >
        {(data) => (
          <>
            <Table aria-label="MCP templates">
              <TableHeader>
                <TableRow>
                  <TableHead>Name</TableHead>
                  <TableHead>Status</TableHead>
                  <TableHead>Version</TableHead>
                  <TableHead>Authentication</TableHead>
                  <TableHead>Updated</TableHead>
                </TableRow>
              </TableHeader>
              <TableBody>
                {data.content.map((template) => (
                  <TableRow key={template.id}>
                    <TableCell className="min-w-64 whitespace-normal [overflow-wrap:anywhere]">
                      <Link
                        className="font-medium text-primary underline-offset-4 hover:underline"
                        to={`/admin/mcp-templates/${template.id}`}
                      >
                        {template.name}
                      </Link>
                      {template.description && <div className="line-clamp-2 text-muted-foreground">{template.description}</div>}
                    </TableCell>
                    <TableCell>
                      <TemplateStatusBadge enabled={template.enabled} />
                    </TableCell>
                    <TableCell>{template.versionNumber}</TableCell>
                    <TableCell>{authenticationLabel(template.authenticationType)}</TableCell>
                    <TableCell>{formatTime(template.updatedAt)}</TableCell>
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

function CreateTemplateDialog({ onClose }: { onClose: () => void }) {
  const session = useSession()
  const me = useCurrentUser()
  const queryClient = useQueryClient()
  const refreshGrants = useRefreshGrants()
  const navigate = useNavigate()
  const create = useMutation({
    mutationFn: (input: McpTemplateInput) => createMcpTemplate(session, input),
    retry: false,
    onSuccess: async (template) => {
      toast.success(`Created ${template.name}`)
      queryClient.setQueryData(mcpTemplateKeys.details(me.id, template.id), template)
      void queryClient.invalidateQueries({ queryKey: mcpTemplateKeys.lists(me.id) })
      await navigate(`/admin/mcp-templates/${template.id}`)
    },
    onError: (error) => {
      if (toRequestError(error).kind === 'forbidden') void refreshGrants()
    },
  })

  return (
    // A request already sent keeps the dialog open, so its outcome is always shown.
    <Dialog open onOpenChange={(open) => !open && !create.isPending && onClose()}>
      <DialogContent>
        <DialogHeader>
          <DialogTitle>Create an MCP template</DialogTitle>
          <DialogDescription>It starts enabled at version 1.</DialogDescription>
        </DialogHeader>
        <McpTemplateForm
          serverError={create.isError && <ChangeError error={create.error} />}
          onSubmit={(input) => {
            if (create.isPending) return
            logDebug('user.action', { action: 'create-mcp-template' })
            create.mutate(input)
          }}
          actions={
            <DialogFooter>
              <Button variant="outline" disabled={create.isPending} onClick={onClose}>
                Cancel
              </Button>
              <Button type="submit" disabled={create.isPending}>
                Create
              </Button>
            </DialogFooter>
          }
        />
      </DialogContent>
    </Dialog>
  )
}
