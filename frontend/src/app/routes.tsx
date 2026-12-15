import type { RouteObject } from 'react-router'
import { AppShell } from '@/app/shell/app-shell'
import type { RouteHandle } from '@/app/shell/page-title'
import { HomePage } from '@/features/home/home-page'
import { NotFoundPage } from '@/features/not-found/not-found-page'

// Fixtures show components that have no real screen yet. Vite drops this branch, and the
// fixture module with it, from production builds.
const fixtureRoutes: RouteObject[] = import.meta.env.DEV
  ? [
      {
        path: '__fixtures',
        handle: {
          title: 'Component fixtures for long page titles, wide tables, forms, dialogs and status messages',
        } satisfies RouteHandle,
        lazy: async () => ({ Component: (await import('@/fixtures/fixtures-page')).FixturesPage }),
      },
    ]
  : []

export const routes: RouteObject[] = [
  {
    element: <AppShell />,
    children: [
      { index: true, element: <HomePage />, handle: { title: 'Home' } satisfies RouteHandle },
      ...fixtureRoutes,
      { path: '*', element: <NotFoundPage />, handle: { title: 'Page not found' } satisfies RouteHandle },
    ],
  },
]
