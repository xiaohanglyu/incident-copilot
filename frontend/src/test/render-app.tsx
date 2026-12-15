import { QueryClientProvider } from '@tanstack/react-query'
import { render } from '@testing-library/react'
import type { ReactNode } from 'react'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { vi } from 'vitest'
import { ApiClient } from '@/api/api-client'
import { createQueryClient } from '@/api/queries'
import { routes } from '@/app/routes'
import { Session } from '@/features/session/session'
import { SessionProvider } from '@/features/session/session-context'
import { testBackend } from './test-backend'

type Backend = ReturnType<typeof testBackend>

/** Everything a screen needs: query cache, session and API client over a test backend. */
export function createTestSession(backend: Backend) {
  const queryClient = createQueryClient()
  const submitLogout = vi.fn()
  const session = new Session({ apiClient: new ApiClient(backend.fetch), queryClient, submitLogout })
  return { queryClient, session, submitLogout }
}

export function TestProviders({ setup, children }: { setup: ReturnType<typeof createTestSession>; children: ReactNode }) {
  return (
    <QueryClientProvider client={setup.queryClient}>
      <SessionProvider session={setup.session}>{children}</SessionProvider>
    </QueryClientProvider>
  )
}

/** Renders the whole app at a path, after loading the session from the backend. */
export async function renderApp(path: string, backend: Backend = testBackend()) {
  const setup = createTestSession(backend)
  await setup.session.load()
  const router = createMemoryRouter(routes, { initialEntries: [path] })
  render(
    <TestProviders setup={setup}>
      <RouterProvider router={router} />
    </TestProviders>,
  )
  return { ...setup, router, backend }
}
