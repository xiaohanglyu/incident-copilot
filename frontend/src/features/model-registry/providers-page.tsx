import { useQuery } from '@tanstack/react-query'
import { Link, useSearchParams } from 'react-router'
import { DEFAULT_PAGE_SIZE } from '@/api/pagination'
import { toRequestError } from '@/api/request-error'
import { PaginationControls } from '@/components/pagination-controls'
import { EmptyState, ErrorState, LoadingState } from '@/components/states'
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from '@/components/ui/table'
import { AccessDenied, RequirePermission } from '@/features/access/access-denied'
import { useCurrentUser, useSession } from '@/features/session/session-context'
import { providerUnavailableReasons } from './availability'
import { fetchProviders, modelRegistryKeys, providerPath } from './model-registry-api'
import { AvailabilityBadge, CredentialBadge, ReadOnlyNote, RegistryTabs } from './registry-parts'

export function ProvidersPage() {
  return (
    <RequirePermission permission="MANAGE_MODEL_CONFIGURATION">
      <Providers />
    </RequirePermission>
  )
}

function Providers() {
  const session = useSession()
  const me = useCurrentUser()
  const [searchParams, setSearchParams] = useSearchParams()
  const page = Math.max(Number.parseInt(searchParams.get('page') ?? '0', 10) || 0, 0)
  const providers = useQuery({
    queryKey: modelRegistryKeys.providers(me.id, page, DEFAULT_PAGE_SIZE),
    queryFn: ({ signal }) => fetchProviders(session, page, DEFAULT_PAGE_SIZE, signal),
  })

  if (providers.status === 'error' && toRequestError(providers.error).kind === 'forbidden') return <AccessDenied />

  return (
    <div className="flex min-w-0 flex-col gap-4">
      <RegistryTabs />
      <ReadOnlyNote />
      {providers.status === 'pending' && <LoadingState label="Loading providers…" />}
      {providers.status === 'error' && (
        <ErrorState
          error={toRequestError(providers.error)}
          onRetry={toRequestError(providers.error).isRetryable ? () => void providers.refetch() : undefined}
        />
      )}
      {providers.status === 'success' && providers.data.totalElements === 0 && (
        <EmptyState title="No providers are configured">Providers are added in the backend configuration, models.yml.</EmptyState>
      )}
      {providers.status === 'success' && providers.data.totalElements > 0 && (
        <>
          <p className="text-sm text-muted-foreground">
            {providers.data.totalElements} {providers.data.totalElements === 1 ? 'provider' : 'providers'}
          </p>
          <Table aria-label="Providers">
            <TableHeader>
              <TableRow>
                <TableHead>Provider</TableHead>
                <TableHead>Type</TableHead>
                <TableHead>Key</TableHead>
                <TableHead>Availability</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {providers.data.content.map((provider) => (
                <TableRow key={provider.id}>
                  <TableCell>
                    <Link className="font-medium text-primary underline-offset-4 hover:underline" to={providerPath(provider.id)}>
                      {provider.name}
                    </Link>
                    <div className="font-mono text-xs text-muted-foreground">{provider.id}</div>
                  </TableCell>
                  <TableCell className="font-mono text-xs">{provider.type}</TableCell>
                  <TableCell>
                    <CredentialBadge status={provider.credentialStatus} />
                  </TableCell>
                  <TableCell>
                    <AvailabilityBadge isAvailable={provider.available} />
                    {providerUnavailableReasons(provider).map((reason) => (
                      <div key={reason} className="mt-1 text-xs text-muted-foreground">
                        {reason}
                      </div>
                    ))}
                  </TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
          <PaginationControls
            page={page}
            totalPages={providers.data.totalPages}
            onPageChange={(next) => setSearchParams(next === 0 ? {} : { page: String(next) })}
          />
        </>
      )}
    </div>
  )
}
