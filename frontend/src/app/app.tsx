import { QueryClientProvider, type QueryClient } from '@tanstack/react-query'
import { createBrowserRouter, RouterProvider } from 'react-router'
import type { ApiClient } from '@/api/api-client'
import { ApiClientProvider } from '@/api/api-client-context'
import { Toaster } from '@/components/ui/sonner'
import { routes } from './routes'

const router = createBrowserRouter(routes)

export function App({ apiClient, queryClient }: { apiClient: ApiClient; queryClient: QueryClient }) {
  return (
    <ApiClientProvider client={apiClient}>
      <QueryClientProvider client={queryClient}>
        <RouterProvider router={router} />
        <Toaster />
      </QueryClientProvider>
    </ApiClientProvider>
  )
}
