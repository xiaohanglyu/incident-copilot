import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import { renderApp } from '@/test/render-app'
import { adminGrants, apiError, json, ownerOf, page, testBackend, type TestRequest } from '@/test/test-backend'
import type { Model, ModelProvider } from './model-registry-api'

const providers: ModelProvider[] = [
  { id: 'local', name: 'Local', type: 'OPENAI_COMPATIBLE', enabled: false, credentialStatus: 'NOT_REQUIRED', available: false },
  { id: 'missing', name: 'Missing key', type: 'OPENAI_COMPATIBLE', enabled: true, credentialStatus: 'MISSING', available: false },
  { id: 'primary', name: 'Primary', type: 'OPENAI_COMPATIBLE', enabled: true, credentialStatus: 'CONFIGURED', available: true },
]

const model = (id: string, providerId: string, overrides: Partial<Model> = {}): Model => ({
  id,
  providerId,
  name: 'shared-chat',
  displayName: `${id} display`,
  contextWindow: 131072,
  maxOutputTokens: 8192,
  tokenizer: 'example-tokenizer',
  enabled: true,
  available: providers.find((provider) => provider.id === providerId)!.available,
  ...overrides,
})

const models: Model[] = [
  model('local-small', 'local'),
  model('missing-chat', 'missing'),
  model('primary-chat', 'primary'),
  model('primary-old', 'primary', { enabled: false, available: false, contextWindow: 4096, maxOutputTokens: 4096 }),
]

function filtered({ search }: TestRequest) {
  const providerId = search.get('providerId')
  return page(
    models.filter((candidate) => !providerId || candidate.providerId === providerId),
    search,
  )
}

function registryBackend(overrides: Parameters<typeof testBackend>[0] = {}) {
  return testBackend({
    grants: adminGrants,
    ...overrides,
    handlers: {
      'GET /api/v1/projects': ({ search }) => page([], search),
      'GET /api/v1/model-providers': ({ search }) => page(providers, search),
      'GET /api/v1/models': filtered,
      ...Object.fromEntries(models.map((candidate) => [`GET /api/v1/models/${candidate.id}`, () => json(candidate)])),
      ...Object.fromEntries(providers.map((candidate) => [`GET /api/v1/model-providers/${candidate.id}`, () => json(candidate)])),
      ...overrides.handlers,
    },
  })
}

const row = (name: string) => screen.getByRole('table', { name: 'Models' }).querySelector(`tr:has(a[href$="${name}"])`) as HTMLElement

describe('Model Registry', () => {
  it('shows admins every model with its limits, tokenizer and why it is unavailable', async () => {
    await renderApp('/admin/models', registryBackend())

    const table = await screen.findByRole('table', { name: 'Models' })
    expect(within(table).getAllByRole('row')).toHaveLength(5)
    expect(screen.getByText('4 models')).toBeInTheDocument()
    expect(within(row('primary-chat')).getByText('Available')).toBeInTheDocument()
    expect(within(row('primary-chat')).getByText('131,072 tokens')).toBeInTheDocument()
    expect(within(row('primary-chat')).getByText('8,192 tokens')).toBeInTheDocument()
    expect(within(row('primary-chat')).getByText('example-tokenizer')).toBeInTheDocument()
    expect(within(row('primary-old')).getByText('The model is disabled.')).toBeInTheDocument()
    expect(within(row('local-small')).getByText('The provider is disabled.')).toBeInTheDocument()
    expect(within(row('missing-chat')).getByText('The provider’s key is missing.')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /edit|save|delete/i })).not.toBeInTheDocument()
  })

  it('filters by provider through the URL and asks the server for that provider only', async () => {
    const backend = registryBackend()
    const { router } = await renderApp('/admin/models', backend)
    await screen.findByRole('table', { name: 'Models' })

    await userEvent.selectOptions(screen.getByLabelText('Provider'), 'primary')

    await waitFor(() => expect(screen.getByText('2 models')).toBeInTheDocument())
    expect(router.state.location.search).toBe('?providerId=primary')
    expect(backend.calls('GET', '/api/v1/models').some(([input]) => String(input).includes('providerId=primary'))).toBe(true)
  })

  it('pages through models', async () => {
    const many = Array.from({ length: 12 }, (_, index) => model(`m-${String(index).padStart(2, '0')}`, 'primary'))
    const backend = registryBackend({ handlers: { 'GET /api/v1/models': ({ search }) => page(many, search) } })
    await renderApp('/admin/models', backend)
    await screen.findByText('m-00 display')

    await userEvent.click(screen.getByRole('button', { name: /next/i }))

    expect(await screen.findByText('m-10 display')).toBeInTheDocument()
    expect(screen.queryByText('m-00 display')).not.toBeInTheDocument()
  })

  it('shows an empty registry', async () => {
    await renderApp(
      '/admin/models',
      registryBackend({
        handlers: {
          'GET /api/v1/model-providers': ({ search }) => page([], search),
          'GET /api/v1/models': ({ search }) => page([], search),
        },
      }),
    )

    expect(await screen.findByText('No models are configured')).toBeInTheDocument()
  })

  it('says when the chosen provider has no models', async () => {
    await renderApp(
      '/admin/models?providerId=primary',
      registryBackend({ handlers: { 'GET /api/v1/models': ({ search }) => page([], search) } }),
    )

    expect(await screen.findByText('This provider has no models')).toBeInTheDocument()
  })

  it('shows loading, then a retryable error, then the models', async () => {
    let isFailing = true
    await renderApp(
      '/admin/models',
      registryBackend({
        handlers: {
          'GET /api/v1/models': (request) => (isFailing ? apiError(503, 'SERVICE_UNAVAILABLE', 'Try later') : filtered(request)),
        },
      }),
    )

    expect(await screen.findByRole('button', { name: 'Try again' })).toBeInTheDocument()
    isFailing = false
    await userEvent.click(screen.getByRole('button', { name: 'Try again' }))

    expect(await screen.findByRole('table', { name: 'Models' })).toBeInTheDocument()
  })

  it('lists providers with their key status', async () => {
    await renderApp('/admin/model-providers', registryBackend())

    const table = await screen.findByRole('table', { name: 'Providers' })
    expect(within(table).getByText('Not required')).toBeInTheDocument()
    expect(within(table).getByText('Missing')).toBeInTheDocument()
    expect(within(table).getByText('Configured')).toBeInTheDocument()
    expect(within(table).getByText('The provider’s key is missing.')).toBeInTheDocument()
  })

  it('shows a model’s details and its provider’s state', async () => {
    await renderApp('/admin/models/missing-chat', registryBackend())

    expect(await screen.findByRole('heading', { name: 'missing-chat display' })).toBeInTheDocument()
    expect(screen.getByText('shared-chat')).toBeInTheDocument()
    expect(screen.getByText('example-tokenizer')).toBeInTheDocument()
    expect(await screen.findByText('The provider’s key is missing.')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Missing key' })).toHaveAttribute('href', '/admin/model-providers/missing')
  })

  it('says an unknown model was not found', async () => {
    await renderApp('/admin/models/nobody', registryBackend())

    expect(await screen.findByText('Model not found')).toBeInTheDocument()
  })

  it('shows a provider’s details and links to its models', async () => {
    await renderApp('/admin/model-providers/local', registryBackend())

    expect(await screen.findByRole('heading', { name: 'Local' })).toBeInTheDocument()
    expect(screen.getByText('The provider is disabled.')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'View its models' })).toHaveAttribute('href', '/admin/models?providerId=local')
  })

  it('hides the registry from non-admins and denies direct URLs without asking the server', async () => {
    const backend = registryBackend({ grants: ownerOf('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa') })
    await renderApp('/admin/models/primary-chat', backend)

    expect(await screen.findByText("You don't have access to this page")).toBeInTheDocument()
    expect(screen.queryByRole('link', { name: 'Model Registry' })).not.toBeInTheDocument()
    expect(backend.calls('GET', '/api/v1/models/primary-chat')).toHaveLength(0)
  })

  it('denies the page when the server refuses, and keeps the session', async () => {
    const { session } = await renderApp(
      '/admin/models',
      registryBackend({ handlers: { 'GET /api/v1/models': () => apiError(403, 'FORBIDDEN') } }),
    )

    expect(await screen.findByText("You don't have access to this page")).toBeInTheDocument()
    expect(session.getState().status).toBe('authenticated')
  })
})
