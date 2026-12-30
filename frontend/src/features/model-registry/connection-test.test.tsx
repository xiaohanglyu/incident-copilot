import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import { captureLogs } from '@/test/capture-logs'
import { renderApp } from '@/test/render-app'
import { adminGrants, apiError, deferred, json, page, testBackend } from '@/test/test-backend'
import { formatDuration } from './connection-test'
import type { ConnectionTestResult, Model, ModelProvider } from './model-registry-api'

const local: ModelProvider = { id: 'local', name: 'Local llama', type: 'OPENAI_COMPATIBLE', enabled: true, credentialStatus: 'NOT_REQUIRED', available: true }
const off: ModelProvider = { id: 'off', name: 'Off', type: 'OPENAI_COMPATIBLE', enabled: false, credentialStatus: 'NOT_REQUIRED', available: false }

const model = (id: string, name: string): Model => ({
  id,
  providerId: 'local',
  name,
  displayName: `${id} display`,
  contextWindow: 8192,
  maxOutputTokens: 1024,
  tokenizer: 't',
  enabled: true,
  available: true,
})
const models = [model('local-a', 'a.gguf'), model('local-b', 'b.gguf')]

const result = (outcome: ConnectionTestResult['outcome']): ConnectionTestResult => ({
  providerId: 'local',
  outcome,
  checkedAt: '2026-12-16T21:40:12Z',
  durationMs: outcome === 'CONNECTED' ? 182 : 10000,
  models: [
    { modelId: 'local-a', listed: outcome === 'CONNECTED' ? true : null },
    { modelId: 'local-b', listed: outcome === 'CONNECTED' ? false : null },
  ],
})

function backend(answer: () => Response | Promise<Response>) {
  return testBackend({
    grants: adminGrants,
    handlers: {
      'GET /api/v1/projects': ({ search }) => page([], search),
      'GET /api/v1/model-providers/local': () => json(local),
      'GET /api/v1/model-providers/off': () => json(off),
      'GET /api/v1/models': ({ search }) => page(models, search),
      'GET /api/v1/models/local-a': () => json(models[0]),
      'POST /api/v1/model-providers/local/connection-tests': answer,
    },
  })
}

describe('Provider connection test', () => {
  it('explains that Available comes from configuration and tests nothing until asked', async () => {
    const server = backend(() => json(result('CONNECTED')))
    await renderApp('/admin/model-providers/local', server)

    expect(await screen.findByText(/Based on configuration only/)).toBeInTheDocument()
    expect(screen.getByText(/Not tested yet/)).toBeInTheDocument()
    expect(server.calls('POST', '/api/v1/model-providers/local/connection-tests')).toHaveLength(0)
  })

  it('shows a running state, then which configured models the provider lists', async () => {
    const answer = deferred<Response>()
    const server = backend(() => answer.promise)
    await renderApp('/admin/model-providers/local', server)

    await userEvent.click(await screen.findByRole('button', { name: 'Test connection' }))
    expect(screen.getByRole('button', { name: 'Testing…' })).toBeDisabled()
    expect(screen.getByText('Contacting the provider…')).toBeInTheDocument()

    answer.resolve(json(result('CONNECTED')))
    expect(await screen.findByText('Connected')).toBeInTheDocument()
    expect(screen.getByText(/182 ms/)).toBeInTheDocument()
    const listings = screen.getByRole('list', { name: 'Configured models' })
    expect(within(listings).getByText('local-a display').closest('li')).toHaveTextContent('Listed')
    expect(within(listings).getByText('local-b display').closest('li')).toHaveTextContent('Not listed')
    expect(screen.getByRole('button', { name: 'Test again' })).toBeEnabled()
    expect(server.calls('POST', '/api/v1/model-providers/local/connection-tests')).toHaveLength(1)
  })

  it('logs each test with its provider', async () => {
    const logs = captureLogs()
    await renderApp('/admin/model-providers/local', backend(() => json(result('CONNECTED'))))

    await userEvent.click(await screen.findByRole('button', { name: 'Test connection' }))
    await userEvent.click(await screen.findByRole('button', { name: 'Test again' }))

    expect(logs.find('user.action', { action: 'test-provider-connection', providerId: 'local' })).toHaveLength(2)
  })

  it('says what to check when the provider does not answer, and leaves listing unknown', async () => {
    await renderApp('/admin/model-providers/local', backend(() => json(result('TIMEOUT'))))

    await userEvent.click(await screen.findByRole('button', { name: 'Test connection' }))

    expect(await screen.findByText('Timed out')).toBeInTheDocument()
    expect(screen.getByText(/the machine is awake/)).toBeInTheDocument()
    expect(screen.getByText(/10\.0 s/)).toBeInTheDocument()
    expect(within(screen.getByRole('list', { name: 'Configured models' })).getAllByText('Unknown')).toHaveLength(2)
  })

  it('reports only the model on a model page, and tests its provider', async () => {
    const server = backend(() => json(result('CONNECTED')))
    await renderApp('/admin/models/local-a', server)

    expect(await screen.findByText(/Tests the provider Local llama/)).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Test connection' }))

    expect(await screen.findByText('The provider lists this model.')).toBeInTheDocument()
    expect(screen.queryByRole('list', { name: 'Configured models' })).not.toBeInTheDocument()
  })

  it('offers no test for a provider that is disabled or missing its key', async () => {
    const server = backend(() => json(result('CONNECTED')))
    await renderApp('/admin/model-providers/off', server)

    const button = await screen.findByRole('button', { name: 'Test connection' })
    expect(button).toBeDisabled()
    expect(button).toHaveAccessibleDescription('The provider can be tested once it is enabled and has its key.')
    expect(screen.queryByText(/Based on configuration only/)).not.toBeInTheDocument()
  })

  it('shows a refused test as an error with its request ID', async () => {
    await renderApp(
      '/admin/model-providers/local',
      backend(() => apiError(409, 'CONNECTION_TEST_NOT_SUPPORTED', 'Connection tests are not supported for this provider type.')),
    )

    await userEvent.click(await screen.findByRole('button', { name: 'Test connection' }))

    const alert = await screen.findByRole('alert')
    expect(alert).toHaveTextContent("We couldn't run the test")
    expect(alert).toHaveTextContent('Connection tests are not supported for this provider type.')
    expect(screen.getByRole('button', { name: 'Test connection' })).toBeEnabled()
  })

  it('formats short and long durations', () => {
    expect(formatDuration(182)).toBe('182 ms')
    expect(formatDuration(10000)).toBe('10.0 s')
  })
})
