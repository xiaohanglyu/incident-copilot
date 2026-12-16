import { useQuery } from '@tanstack/react-query'
import { Link, useParams } from 'react-router'
import { toRequestError } from '@/api/request-error'
import { ErrorState, LoadingState } from '@/components/states'
import { AccessDenied, RequirePermission } from '@/features/access/access-denied'
import { useCurrentUser, useSession } from '@/features/session/session-context'
import { formatTokens, modelUnavailableReasons } from './availability'
import { fetchModel, fetchProvider, modelRegistryKeys } from './model-registry-api'
import { ConnectionTest } from './connection-test'
import { AvailabilityBadge, AvailabilityNote, Field, ProviderLink } from './registry-parts'

export function ModelDetailPage() {
  return (
    <RequirePermission permission="MANAGE_MODEL_CONFIGURATION">
      <ModelDetail modelId={useParams().modelId!} />
    </RequirePermission>
  )
}

function ModelDetail({ modelId }: { modelId: string }) {
  const session = useSession()
  const me = useCurrentUser()
  const model = useQuery({
    queryKey: modelRegistryKeys.model(me.id, modelId),
    queryFn: ({ signal }) => fetchModel(session, modelId, signal),
  })
  const providerId = model.data?.providerId
  const provider = useQuery({
    queryKey: modelRegistryKeys.provider(me.id, providerId ?? ''),
    queryFn: ({ signal }) => fetchProvider(session, providerId!, signal),
    enabled: providerId !== undefined,
  })

  if (model.status === 'pending') return <LoadingState label="Loading model…" />
  if (model.status === 'error') {
    const error = toRequestError(model.error)
    if (error.kind === 'forbidden') return <AccessDenied />
    if (error.status === 404) return <ErrorState title="Model not found" error={error} />
    return <ErrorState error={error} onRetry={error.isRetryable ? () => void model.refetch() : undefined} />
  }

  const detail = model.data
  const reasons = modelUnavailableReasons(detail, provider.data)
  return (
    <div className="flex max-w-3xl flex-col gap-6">
      <Link to="/admin/models" className="text-sm text-primary underline-offset-4 hover:underline">
        Back to models
      </Link>
      <section className="flex flex-col gap-3 rounded-lg border bg-white p-4">
        <div className="flex flex-wrap items-center gap-3">
          <h2 className="min-w-0 text-xl font-semibold [overflow-wrap:anywhere]">{detail.displayName}</h2>
          <AvailabilityBadge isAvailable={detail.available} />
        </div>
        {detail.available && <AvailabilityNote />}
        {reasons.length > 0 && (
          <ul aria-label="Why it is unavailable" className="list-disc pl-5 text-sm">
            {reasons.map((reason) => (
              <li key={reason}>{reason}</li>
            ))}
          </ul>
        )}
        {provider.status === 'error' && (
          <ErrorState
            title="We couldn't load its provider"
            error={toRequestError(provider.error)}
            onRetry={toRequestError(provider.error).isRetryable ? () => void provider.refetch() : undefined}
          />
        )}
        <dl className="grid gap-x-6 gap-y-2 text-sm sm:grid-cols-[auto_1fr]">
          <Field label="Model ID" mono>
            {detail.id}
          </Field>
          <Field label="Provider">
            <ProviderLink providerId={detail.providerId} provider={provider.data} />
          </Field>
          <Field label="Name at the provider" mono>
            {detail.name}
          </Field>
          <Field label="Context window">{formatTokens(detail.contextWindow)}</Field>
          <Field label="Max output">{formatTokens(detail.maxOutputTokens)}</Field>
          <Field label="Tokenizer" mono>
            {detail.tokenizer}
          </Field>
          <Field label="Model">{detail.enabled ? 'Enabled' : 'Disabled'}</Field>
        </dl>
      </section>
      <ConnectionTest
        key={detail.id}
        providerId={detail.providerId}
        providerName={provider.data?.name ?? detail.providerId}
        isAvailable={provider.data?.available ?? detail.available}
        models={[detail]}
        modelId={detail.id}
      />
    </div>
  )
}
