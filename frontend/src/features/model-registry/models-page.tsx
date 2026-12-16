import { useQuery } from '@tanstack/react-query'
import { Link, useSearchParams } from 'react-router'
import { DEFAULT_PAGE_SIZE } from '@/api/pagination'
import { toRequestError } from '@/api/request-error'
import { FormField } from '@/components/form-field'
import { PaginationControls } from '@/components/pagination-controls'
import { EmptyState, ErrorState, LoadingState } from '@/components/states'
import { NativeSelect } from '@/components/ui/native-select'
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from '@/components/ui/table'
import { AccessDenied, RequirePermission } from '@/features/access/access-denied'
import { useCurrentUser, useSession } from '@/features/session/session-context'
import { formatTokens, modelUnavailableReasons } from './availability'
import { fetchAllProviders, fetchModels, modelPath, modelRegistryKeys } from './model-registry-api'
import { AvailabilityBadge, ProviderLink, ReadOnlyNote, RegistryTabs } from './registry-parts'

export function ModelsPage() {
  return (
    <RequirePermission permission="MANAGE_MODEL_CONFIGURATION">
      <Models />
    </RequirePermission>
  )
}

/** The provider filter and the page live in the URL. */
function Models() {
  const session = useSession()
  const me = useCurrentUser()
  const [searchParams, setSearchParams] = useSearchParams()
  const providerId = searchParams.get('providerId') || undefined
  const page = Math.max(Number.parseInt(searchParams.get('page') ?? '0', 10) || 0, 0)
  const providers = useQuery({
    queryKey: modelRegistryKeys.allProviders(me.id),
    queryFn: ({ signal }) => fetchAllProviders(session, signal),
  })
  const models = useQuery({
    queryKey: modelRegistryKeys.models(me.id, providerId, page, DEFAULT_PAGE_SIZE),
    queryFn: ({ signal }) => fetchModels(session, providerId, page, DEFAULT_PAGE_SIZE, signal),
  })

  function update(next: { providerId?: string; page?: number }) {
    const params = new URLSearchParams()
    const nextProvider = 'providerId' in next ? next.providerId : providerId
    if (nextProvider) params.set('providerId', nextProvider)
    if (next.page) params.set('page', String(next.page))

    setSearchParams(params)
  }

  const errors = [models.error, providers.error].map((error) => (error ? toRequestError(error) : null))
  if (errors.some((error) => error?.kind === 'forbidden')) return <AccessDenied />

  const providersById = new Map((providers.data ?? []).map((provider) => [provider.id, provider]))

  return (
    <div className="flex min-w-0 flex-col gap-4">
      <RegistryTabs />
      <ReadOnlyNote />
      <div className="max-w-sm">
        <FormField label="Provider">
          <NativeSelect
            value={providerId ?? ''}
            disabled={providers.status !== 'success'}
            onChange={(event) => update({ providerId: event.target.value || undefined, page: 0 })}
          >
            <option value="">All providers</option>
            {providers.data?.map((provider) => (
              <option key={provider.id} value={provider.id}>
                {provider.name}
              </option>
            ))}
            {providerId && providers.status === 'success' && !providersById.has(providerId) && (
              <option value={providerId}>Unknown provider ({providerId})</option>
            )}
          </NativeSelect>
        </FormField>
      </div>
      {providers.status === 'error' && (
        <ErrorState
          title="We couldn't load the providers"
          error={toRequestError(providers.error)}
          onRetry={toRequestError(providers.error).isRetryable ? () => void providers.refetch() : undefined}
        />
      )}
      {models.status === 'pending' && <LoadingState label="Loading models…" />}
      {models.status === 'error' && (
        <ErrorState
          error={toRequestError(models.error)}
          onRetry={toRequestError(models.error).isRetryable ? () => void models.refetch() : undefined}
        />
      )}
      {models.status === 'success' && models.data.totalElements === 0 && (
        <EmptyState title={providerId ? 'This provider has no models' : 'No models are configured'}>
          {providerId
            ? 'Choose another provider, or all providers.'
            : 'Models are added in the backend configuration, models.yml.'}
        </EmptyState>
      )}
      {models.status === 'success' && models.data.totalElements > 0 && (
        <>
          <p className="text-sm text-muted-foreground">
            {models.data.totalElements} {models.data.totalElements === 1 ? 'model' : 'models'}
          </p>
          <Table aria-label="Models">
            <TableHeader>
              <TableRow>
                <TableHead>Model</TableHead>
                <TableHead>Provider</TableHead>
                <TableHead>Context window</TableHead>
                <TableHead>Max output</TableHead>
                <TableHead>Tokenizer</TableHead>
                <TableHead>Availability</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {models.data.content.map((model) => (
                <TableRow key={model.id}>
                  <TableCell>
                    <Link className="font-medium text-primary underline-offset-4 hover:underline" to={modelPath(model.id)}>
                      {model.displayName}
                    </Link>
                    <div className="font-mono text-xs text-muted-foreground">{model.id}</div>
                  </TableCell>
                  <TableCell>
                    <ProviderLink providerId={model.providerId} provider={providersById.get(model.providerId)} />
                  </TableCell>
                  <TableCell>{formatTokens(model.contextWindow)}</TableCell>
                  <TableCell>{formatTokens(model.maxOutputTokens)}</TableCell>
                  <TableCell className="font-mono text-xs">{model.tokenizer}</TableCell>
                  <TableCell>
                    <AvailabilityBadge isAvailable={model.available} />
                    {modelUnavailableReasons(model, providersById.get(model.providerId)).map((reason) => (
                      <div key={reason} className="mt-1 text-xs text-muted-foreground">
                        {reason}
                      </div>
                    ))}
                  </TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
          <PaginationControls page={page} totalPages={models.data.totalPages} onPageChange={(next) => update({ page: next })} />
        </>
      )}
    </div>
  )
}
