import { useQuery } from '@tanstack/react-query'
import { Link, useParams } from 'react-router'
import { MAX_PAGE_SIZE } from '@/api/pagination'
import { toRequestError } from '@/api/request-error'
import { ErrorState, LoadingState } from '@/components/states'
import { AccessDenied, RequirePermission } from '@/features/access/access-denied'
import { useCurrentUser, useSession } from '@/features/session/session-context'
import { providerUnavailableReasons } from './availability'
import { ConnectionTest } from './connection-test'
import { fetchModels, fetchProvider, modelRegistryKeys } from './model-registry-api'
import { AvailabilityBadge, AvailabilityNote, CredentialBadge, Field } from './registry-parts'

export function ProviderDetailPage() {
  return (
    <RequirePermission permission="MANAGE_MODEL_CONFIGURATION">
      <ProviderDetail providerId={useParams().providerId!} />
    </RequirePermission>
  )
}

function ProviderDetail({ providerId }: { providerId: string }) {
  const session = useSession()
  const me = useCurrentUser()
  const provider = useQuery({
    queryKey: modelRegistryKeys.provider(me.id, providerId),
    queryFn: ({ signal }) => fetchProvider(session, providerId, signal),
  })
  const models = useQuery({
    queryKey: modelRegistryKeys.models(me.id, providerId, 0, MAX_PAGE_SIZE),
    queryFn: ({ signal }) => fetchModels(session, providerId, 0, MAX_PAGE_SIZE, signal),
  })

  if (provider.status === 'pending') return <LoadingState label="Loading provider…" />
  if (provider.status === 'error') {
    const error = toRequestError(provider.error)
    if (error.kind === 'forbidden') return <AccessDenied />
    if (error.status === 404) return <ErrorState title="Provider not found" error={error} />
    return <ErrorState error={error} onRetry={error.isRetryable ? () => void provider.refetch() : undefined} />
  }

  const detail = provider.data
  const reasons = providerUnavailableReasons(detail)
  return (
    <div className="flex max-w-3xl flex-col gap-6">
      <Link to="/admin/model-providers" className="text-sm text-primary underline-offset-4 hover:underline">
        Back to providers
      </Link>
      <section className="flex flex-col gap-3 rounded-lg border bg-white p-4">
        <div className="flex flex-wrap items-center gap-3">
          <h2 className="min-w-0 text-xl font-semibold [overflow-wrap:anywhere]">{detail.name}</h2>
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
        <dl className="grid gap-x-6 gap-y-2 text-sm sm:grid-cols-[auto_1fr]">
          <Field label="Provider ID" mono>
            {detail.id}
          </Field>
          <Field label="Type" mono>
            {detail.type}
          </Field>
          <Field label="Key">
            <CredentialBadge status={detail.credentialStatus} />
          </Field>
          <Field label="Provider">{detail.enabled ? 'Enabled' : 'Disabled'}</Field>
        </dl>
        <Link
          to={`/admin/models?providerId=${encodeURIComponent(detail.id)}`}
          className="w-fit text-sm font-medium text-primary underline-offset-4 hover:underline"
        >
          View its models
        </Link>
      </section>
      <ConnectionTest
        key={detail.id}
        providerId={detail.id}
        providerName={detail.name}
        isAvailable={detail.available}
        models={models.data?.content}
      />
    </div>
  )
}
