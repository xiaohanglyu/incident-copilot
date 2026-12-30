import { useMutation } from '@tanstack/react-query'
import { LoaderCircle } from 'lucide-react'
import { toRequestError } from '@/api/request-error'
import { ErrorState } from '@/components/states'
import { StatusBadge } from '@/components/status-badge'
import { Button } from '@/components/ui/button'
import { useSession } from '@/features/session/session-context'
import { logDebug } from '@/lib/logger'
import { testConnection, type ConnectionOutcome, type ConnectionTestResult, type Model } from './model-registry-api'

const OUTCOMES: Record<ConnectionOutcome, { label: string; message: string; hint?: string }> = {
  CONNECTED: { label: 'Connected', message: 'The provider answered and listed its models.' },
  TIMEOUT: {
    label: 'Timed out',
    message: 'The provider did not answer in time.',
    hint: 'Check that the machine is awake, the address is right, and a firewall allows the port.',
  },
  UNREACHABLE: {
    label: 'Unreachable',
    message: 'The connection was refused or the host could not be found.',
    hint: 'Check that the model server is running and accepts connections from the network, not only from localhost.',
  },
  AUTHENTICATION_FAILED: {
    label: 'Key refused',
    message: 'The provider rejected the configured key.',
    hint: 'Check the key in the backend environment, then restart the backend.',
  },
  PROVIDER_ERROR: {
    label: 'Provider error',
    message: 'The provider answered, but not with a model list.',
    hint: 'Check that the base URL points at an OpenAI-compatible endpoint, usually ending in /v1.',
  },
}

export function formatDuration(durationMs: number): string {
  return durationMs < 1000 ? `${durationMs} ms` : `${(durationMs / 1000).toFixed(1)} s`
}

/**
 * Tests whether the backend can reach a provider. On a model's page, `modelId` names the
 * model whose listing to report; on a provider's page, every model is listed.
 */
export function ConnectionTest({
  providerId,
  providerName,
  isAvailable,
  models,
  modelId,
}: {
  providerId: string
  providerName: string
  isAvailable: boolean
  models: Model[] | undefined
  modelId?: string
}) {
  const session = useSession()
  const test = useMutation({ mutationFn: () => testConnection(session, providerId), retry: false })
  const isRunning = test.isPending

  function submit() {
    logDebug('user.action', { action: 'test-provider-connection', providerId })
    test.mutate()
  }

  return (
    <section aria-labelledby="connection-heading" className="flex flex-col gap-3 rounded-lg border bg-white p-4">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex min-w-0 flex-col gap-0.5">
          <h3 id="connection-heading" className="font-semibold">
            Connection
          </h3>
          <p className="text-sm text-muted-foreground">
            {modelId ? `Tests the provider ${providerName}.` : 'Asks the provider for its model list.'} Sends no prompt.
          </p>
        </div>
        <Button
          className="min-h-11 w-full sm:w-auto"
          disabled={!isAvailable || isRunning}
          aria-describedby={isAvailable ? undefined : 'connection-unavailable'}
          onClick={submit}
        >
          {isRunning && <LoaderCircle aria-hidden="true" className="animate-spin" />}
          {isRunning ? 'Testing…' : test.data ? 'Test again' : 'Test connection'}
        </Button>
      </div>
      {!isAvailable && (
        <p id="connection-unavailable" className="text-sm text-muted-foreground">
          The provider can be tested once it is enabled and has its key.
        </p>
      )}
      <div role="status">
        {isRunning && <p className="rounded-md bg-muted p-3 text-sm">Contacting the provider…</p>}
        {!isRunning && test.data && <Result result={test.data} models={models} modelId={modelId} />}
        {!isRunning && !test.data && !test.error && isAvailable && (
          <p className="rounded-md border border-dashed p-3 text-sm text-muted-foreground">
            Not tested yet. Results are not saved and clear when you leave the page.
          </p>
        )}
      </div>
      {!isRunning && test.error && (
        <ErrorState
          title="We couldn't run the test"
          error={toRequestError(test.error)}
          onRetry={toRequestError(test.error).isRetryable ? submit : undefined}
        />
      )}
    </section>
  )
}

function Result({ result, models, modelId }: { result: ConnectionTestResult; models: Model[] | undefined; modelId?: string }) {
  const outcome = OUTCOMES[result.outcome]
  const isConnected = result.outcome === 'CONNECTED'
  const tone = isConnected ? 'border-green-200 bg-green-50' : 'border-orange-200 bg-orange-50'
  return (
    <div className="flex flex-col gap-3">
      <div className={`flex flex-col gap-1.5 rounded-md border p-3 ${tone}`}>
        <div className="flex flex-wrap items-center gap-2">
          <StatusBadge tone={isConnected ? 'success' : 'warning'}>{outcome.label}</StatusBadge>
          <span className="text-sm text-muted-foreground">
            Checked at {new Date(result.checkedAt).toLocaleTimeString()} · {formatDuration(result.durationMs)}
          </span>
        </div>
        <p className="text-sm">{outcome.message}</p>
        {outcome.hint && <p className="text-sm text-muted-foreground">{outcome.hint}</p>}
      </div>
      {modelId ? (
        <p className="text-sm">{listingSentence(result.models.find((model) => model.modelId === modelId)?.listed ?? null)}</p>
      ) : (
        <Listings result={result} models={models} />
      )}
    </div>
  )
}

function listingSentence(listed: boolean | null) {
  if (listed === true) return 'The provider lists this model.'
  if (listed === false) return 'The provider does not list this model. Check its name at the provider.'
  return 'Whether the provider lists this model is unknown until the provider answers.'
}

function Listings({ result, models }: { result: ConnectionTestResult; models: Model[] | undefined }) {
  if (result.models.length === 0) return <p className="text-sm text-muted-foreground">This provider has no configured models.</p>

  const byId = new Map(models?.map((model) => [model.id, model]))
  return (
    <ul aria-label="Configured models" className="flex flex-col divide-y rounded-md border text-sm">
      {result.models.map((listing) => {
        const model = byId.get(listing.modelId)
        return (
          <li key={listing.modelId} className="flex flex-wrap items-center justify-between gap-2 p-3">
            <span className="min-w-0 [overflow-wrap:anywhere]">
              {model?.displayName ?? listing.modelId}
              {model && <span className="ml-2 font-mono text-xs text-muted-foreground">{model.name}</span>}
            </span>
            <span className={listing.listed === false ? 'text-orange-800' : 'text-muted-foreground'}>
              {listing.listed === null ? 'Unknown' : listing.listed ? 'Listed' : 'Not listed'}
            </span>
          </li>
        )
      })}
    </ul>
  )
}
