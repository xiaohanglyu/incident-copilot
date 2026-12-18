import { useQuery, type UseQueryResult } from '@tanstack/react-query'
import { Fragment, useState } from 'react'
import { useParams, useSearchParams } from 'react-router'
import type { Page } from '@/api/decoders'
import { DEFAULT_PAGE_SIZE } from '@/api/pagination'
import { toRequestError } from '@/api/request-error'
import { PaginationControls } from '@/components/pagination-controls'
import { EmptyState, ErrorState, LoadingState } from '@/components/states'
import { StatusBadge } from '@/components/status-badge'
import { Button } from '@/components/ui/button'
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from '@/components/ui/table'
import { AccessDenied, RequirePermission } from '@/features/access/access-denied'
import { useCurrentUser, useSession } from '@/features/session/session-context'
import { TestTool } from './test-tool'
import { ToolDetails } from './tool-details'
import { fetchProjectTools, fetchTools, riskLabel, sourceLabel, toolKeys, type Tool } from './tool-api'

/** Admin → Tools: every registered tool, including unavailable ones. */
export function ToolsPage() {
  return (
    <RequirePermission permission="VIEW_TOOL_REGISTRY">
      <AllTools />
    </RequirePermission>
  )
}

/** Project → Tools: only the tools available in the project. */
export function ProjectToolsPage() {
  const projectId = useParams().projectId!
  return (
    <RequirePermission permission="VIEW_PROJECT_TOOLS" projectId={projectId}>
      {/* A new project starts with nothing open and no earlier project's tools. */}
      <ProjectTools key={projectId} projectId={projectId} />
    </RequirePermission>
  )
}

function usePageParam() {
  const [searchParams, setSearchParams] = useSearchParams()
  const page = Math.max(Number.parseInt(searchParams.get('page') ?? '0', 10) || 0, 0)
  const setPage = (next: number) => setSearchParams(next ? { page: String(next) } : {})
  return [page, setPage] as const
}

function AllTools() {
  const session = useSession()
  const me = useCurrentUser()
  const [page, setPage] = usePageParam()
  const tools = useQuery({
    queryKey: toolKeys.all(me.id, page, DEFAULT_PAGE_SIZE),
    queryFn: ({ signal }) => fetchTools(session, page, DEFAULT_PAGE_SIZE, signal),
  })
  return (
    <ToolList
      tools={tools}
      page={page}
      onPageChange={setPage}
      note="Every registered tool, including unavailable ones. Read-only: tools come from the backend and change when it restarts."
      emptyTitle="No tools are registered"
    />
  )
}

function ProjectTools({ projectId }: { projectId: string }) {
  const session = useSession()
  const me = useCurrentUser()
  const [page, setPage] = usePageParam()
  const tools = useQuery({
    queryKey: toolKeys.project(me.id, projectId, page, DEFAULT_PAGE_SIZE),
    queryFn: ({ signal }) => fetchProjectTools(session, projectId, page, DEFAULT_PAGE_SIZE, signal),
  })
  return (
    <ToolList
      tools={tools}
      page={page}
      onPageChange={setPage}
      projectId={projectId}
      note="The tools available to investigations in this project. Read-only."
      emptyTitle="No tools are available in this project"
    />
  )
}

function ToolList({
  tools,
  projectId,
  page,
  onPageChange,
  note,
  emptyTitle,
}: {
  projectId?: string
  tools: UseQueryResult<Page<Tool>>
  page: number
  onPageChange: (page: number) => void
  note: string
  emptyTitle: string
}) {
  const [openTool, setOpenTool] = useState<string | null>(null)

  if (tools.status === 'error' && toRequestError(tools.error).kind === 'forbidden') return <AccessDenied />

  return (
    <div className="flex min-w-0 flex-col gap-4">
      <h2 className="text-xl font-semibold">Tools</h2>
      <p className="text-sm text-muted-foreground">{note}</p>
      {tools.status === 'pending' && <LoadingState label="Loading tools…" />}
      {tools.status === 'error' && (
        <ErrorState
          error={toRequestError(tools.error)}
          onRetry={toRequestError(tools.error).isRetryable ? () => void tools.refetch() : undefined}
        />
      )}
      {tools.status === 'success' && tools.data.totalElements === 0 && <EmptyState title={emptyTitle} />}
      {tools.status === 'success' && tools.data.totalElements > 0 && (
        <>
          <p className="text-sm text-muted-foreground">
            {tools.data.totalElements} {tools.data.totalElements === 1 ? 'tool' : 'tools'}
          </p>
          <Table aria-label="Tools">
            <TableHeader>
              <TableRow>
                <TableHead>Tool</TableHead>
                <TableHead>Source</TableHead>
                <TableHead>Risk level</TableHead>
                <TableHead>Availability</TableHead>
                <TableHead>
                  <span className="sr-only">Details</span>
                </TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {tools.data.content.map((tool) => {
                const isOpen = openTool === tool.name
                const detailsId = `tool-details-${tool.name}`
                return (
                  <Fragment key={tool.name}>
                    <TableRow data-tool={tool.name}>
                      <TableCell className="min-w-64 whitespace-normal">
                        <div className="font-mono font-medium">{tool.name}</div>
                        <div className="text-muted-foreground">{tool.description}</div>
                      </TableCell>
                      <TableCell>{sourceLabel(tool.source)}</TableCell>
                      <TableCell>{riskLabel(tool.riskLevel)}</TableCell>
                      <TableCell>
                        {tool.available ? (
                          <StatusBadge tone="success">Available</StatusBadge>
                        ) : (
                          <StatusBadge tone="warning">Unavailable</StatusBadge>
                        )}
                      </TableCell>
                      <TableCell>
                        <Button
                          variant="outline"
                          size="sm"
                          aria-expanded={isOpen}
                          aria-controls={isOpen ? detailsId : undefined}
                          aria-label={`${isOpen ? 'Hide' : 'Show'} inputs and permissions of ${tool.name}`}
                          onClick={() => setOpenTool(isOpen ? null : tool.name)}
                        >
                          {isOpen ? 'Hide details' : 'Details'}
                        </Button>
                      </TableCell>
                    </TableRow>
                    {isOpen && (
                      <TableRow id={detailsId}>
                        <TableCell colSpan={5} className="whitespace-normal bg-slate-50">
                          <ToolDetails tool={tool} />
                          {projectId && tool.available && tool.riskLevel === 'READ_ONLY' && (
                            <TestTool tool={tool} projectId={projectId} />
                          )}
                        </TableCell>
                      </TableRow>
                    )}
                  </Fragment>
                )
              })}
            </TableBody>
          </Table>
          <PaginationControls page={page} totalPages={tools.data.totalPages} onPageChange={onPageChange} />
        </>
      )}
    </div>
  )
}
