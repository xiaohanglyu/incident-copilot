import { useQuery } from '@tanstack/react-query'
import { Plus, Search } from 'lucide-react'
import { useState, type FormEvent, type ReactNode } from 'react'
import { Link, useParams, useSearchParams } from 'react-router'
import { DEFAULT_PAGE_SIZE } from '@/api/pagination'
import { listQueryOptions } from '@/api/queries'
import { toRequestError } from '@/api/request-error'
import { PaginationControls } from '@/components/pagination-controls'
import { EmptyState, ErrorState, LoadingState } from '@/components/states'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { NativeSelect } from '@/components/ui/native-select'
import { AccessDenied, RequirePermission } from '@/features/access/access-denied'
import { useAccess } from '@/features/access/use-access'
import { useProject } from '@/features/projects/use-projects'
import { useCurrentUser, useSession } from '@/features/session/session-context'
import { userLabel } from '@/features/users/user-api'
import { formatDateTime } from '@/lib/utils'
import {
  incidentList,
  SEVERITIES,
  STATUSES,
  type IncidentFilters,
  type IncidentStatus,
  type IncidentSummary,
  type Severity,
} from './incident-api'
import { IncidentStatusBadge, SeverityBadge, statusLabel } from './incident-labels'

export function IncidentsPage() {
  const projectId = useParams().projectId!
  return (
    <RequirePermission permission="VIEW_INCIDENT" projectId={projectId}>
      <Incidents projectId={projectId} />
    </RequirePermission>
  )
}

const FILTER_NAMES = ['query', 'status', 'severity', 'investigatorId'] as const

function filtersFrom(searchParams: URLSearchParams): IncidentFilters {
  const status = searchParams.get('status')
  const severity = searchParams.get('severity')
  return {
    query: searchParams.get('query') || undefined,
    status: (STATUSES as readonly string[]).includes(status ?? '') ? (status as IncidentStatus) : undefined,
    severity: (SEVERITIES as readonly string[]).includes(severity ?? '') ? (severity as Severity) : undefined,
    investigatorId: searchParams.get('investigatorId') || undefined,
  }
}

/** Search, filters and page live in the URL, so a reload or a shared link shows the same list. */
function Incidents({ projectId }: { projectId: string }) {
  const session = useSession()
  const user = useCurrentUser()
  const access = useAccess()
  const project = useProject(projectId)
  const [searchParams, setSearchParams] = useSearchParams()
  const filters = filtersFrom(searchParams)
  const page = Math.max(Number.parseInt(searchParams.get('page') ?? '0', 10) || 0, 0)
  const [query, setQuery] = useState(filters.query ?? '')
  const incidents = useQuery({
    ...listQueryOptions(session, incidentList(user.id, projectId), { filters, page, size: DEFAULT_PAGE_SIZE }),
  })

  const canCreate = access.can('CREATE_INCIDENT', projectId) && project.data?.status === 'ACTIVE'
  const hasFilters = FILTER_NAMES.some((name) => searchParams.get(name))

  function update(changes: Partial<Record<(typeof FILTER_NAMES)[number], string>>) {
    const next = new URLSearchParams(searchParams)
    for (const [name, value] of Object.entries(changes)) {
      if (value) next.set(name, value)
      else next.delete(name)
    }
    next.delete('page')
    setSearchParams(next)
  }

  function search(event: FormEvent) {
    event.preventDefault()
    update({ query: query.trim() })
  }

  function clearFilters() {
    setQuery('')
    setSearchParams({})
  }

  if (incidents.status === 'error' && toRequestError(incidents.error).kind === 'forbidden') return <AccessDenied />

  return (
    <div className="flex min-w-0 flex-col gap-4">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <h2 className="text-xl font-semibold">Incidents</h2>
        {canCreate && (
          <Button asChild>
            <Link to={`/projects/${projectId}/incidents/new`}>
              <Plus aria-hidden="true" />
              New Incident
            </Link>
          </Button>
        )}
      </div>

      <div className="flex min-w-0 flex-col gap-3 rounded-lg border bg-white p-4">
        <form role="search" onSubmit={search} className="flex min-w-0 gap-2">
          <Label htmlFor="incident-search" className="sr-only">
            Search by incident number or title
          </Label>
          <Input
            id="incident-search"
            type="search"
            placeholder="INC-… or words from the title"
            value={query}
            onChange={(event) => setQuery(event.target.value)}
          />
          <Button type="submit" variant="outline">
            <Search aria-hidden="true" />
            Search
          </Button>
        </form>
        <div className="grid min-w-0 grid-cols-1 gap-3 sm:grid-cols-3">
          <FilterSelect label="Status" value={filters.status ?? ''} onChange={(status) => update({ status })}>
            <option value="">Any status</option>
            {STATUSES.map((status) => (
              <option key={status} value={status}>
                {statusLabel(status)}
              </option>
            ))}
          </FilterSelect>
          <FilterSelect label="Severity" value={filters.severity ?? ''} onChange={(severity) => update({ severity })}>
            <option value="">Any severity</option>
            {SEVERITIES.map((severity) => (
              <option key={severity} value={severity}>
                {severity}
              </option>
            ))}
          </FilterSelect>
          <FilterSelect
            label="Investigator"
            value={filters.investigatorId === user.id ? user.id : filters.investigatorId ? 'other' : ''}
            onChange={(investigatorId) => update({ investigatorId })}
          >
            <option value="">Anyone</option>
            <option value={user.id}>Me</option>
            {filters.investigatorId && filters.investigatorId !== user.id && (
              <option value="other" disabled>
                Someone else
              </option>
            )}
          </FilterSelect>
        </div>
      </div>

      {incidents.status === 'pending' && <LoadingState label="Loading incidents…" />}
      {incidents.status === 'error' && (
        <ErrorState
          error={toRequestError(incidents.error)}
          onRetry={toRequestError(incidents.error).isRetryable ? () => void incidents.refetch() : undefined}
        />
      )}
      {incidents.status === 'success' && incidents.data.totalElements === 0 && hasFilters && (
        <EmptyState title="No incidents match">
          <p>Try other words or filters.</p>
          <Button variant="outline" size="sm" className="mt-2" onClick={clearFilters}>
            Clear search and filters
          </Button>
        </EmptyState>
      )}
      {incidents.status === 'success' && incidents.data.totalElements === 0 && !hasFilters && (
        <EmptyState title="No incidents yet">{canCreate ? 'Report one with New Incident.' : undefined}</EmptyState>
      )}
      {incidents.status === 'success' && incidents.data.totalElements > 0 && (
        <>
          <p className="text-sm text-muted-foreground" aria-live="polite">
            {incidents.data.totalElements} {incidents.data.totalElements === 1 ? 'incident' : 'incidents'}
          </p>
          {incidents.data.content.length === 0 ? (
            <EmptyState title="No incidents on this page" />
          ) : (
            <ul aria-label="Incidents" className="flex min-w-0 flex-col gap-2">
              {incidents.data.content.map((incident) => (
                <IncidentItem key={incident.id} projectId={projectId} incident={incident} />
              ))}
            </ul>
          )}
          <PaginationControls
            page={page}
            totalPages={incidents.data.totalPages}
            onPageChange={(next) => {
              const params = new URLSearchParams(searchParams)
              if (next === 0) params.delete('page')
              else params.set('page', String(next))
              setSearchParams(params)
            }}
          />
        </>
      )}
    </div>
  )
}

function FilterSelect({
  label,
  value,
  onChange,
  children,
}: {
  label: string
  value: string
  onChange: (value: string) => void
  children: ReactNode
}) {
  const id = `incident-filter-${label.toLowerCase()}`
  return (
    <div className="flex min-w-0 flex-col gap-1.5">
      <Label htmlFor={id}>{label}</Label>
      <NativeSelect id={id} value={value} onChange={(event) => onChange(event.target.value)}>
        {children}
      </NativeSelect>
    </div>
  )
}

function IncidentItem({ projectId, incident }: { projectId: string; incident: IncidentSummary }) {
  return (
    <li className="min-w-0 rounded-lg border bg-white">
      <Link
        to={`/projects/${projectId}/incidents/${incident.id}`}
        className="flex min-w-0 flex-col gap-2 p-4 outline-none hover:bg-slate-50 focus-visible:ring-2 focus-visible:ring-ring"
      >
        <div className="flex flex-wrap items-center gap-2">
          <span className="font-mono text-sm text-muted-foreground">{incident.incidentNumber}</span>
          <SeverityBadge severity={incident.severity} />
          <IncidentStatusBadge status={incident.status} />
        </div>
        <span className="font-medium [overflow-wrap:anywhere]">{incident.title}</span>
        <span className="text-sm text-muted-foreground [overflow-wrap:anywhere]">
          Investigator: {userLabel(incident.investigator)} · Reported {formatDateTime(incident.createdAt)}
        </span>
      </Link>
    </li>
  )
}
