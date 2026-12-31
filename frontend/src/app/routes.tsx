import type { RouteObject } from 'react-router'
import { AppShell } from '@/app/shell/app-shell'
import type { RouteHandle } from '@/app/shell/page-title'
import { AdminProjectsPage } from '@/features/admin-projects/admin-projects-page'
import { HomePage } from '@/features/home/home-page'
import { IncidentPage } from '@/features/incidents/incident-page'
import { IncidentsPage } from '@/features/incidents/incidents-page'
import { NewIncidentPage } from '@/features/incidents/new-incident-page'
import { DocumentEditPage, DocumentPage } from '@/features/knowledge/document-page'
import { DocumentVersionPage } from '@/features/knowledge/document-version-page'
import { KnowledgePage } from '@/features/knowledge/knowledge-page'
import { NewDocumentPage } from '@/features/knowledge/new-document-page'
import { McpConnectionPage } from '@/features/mcp-connections/mcp-connection-page'
import { McpConnectionsPage } from '@/features/mcp-connections/mcp-connections-page'
import { McpTemplatePage } from '@/features/mcp-templates/mcp-template-page'
import { McpTemplatesPage } from '@/features/mcp-templates/mcp-templates-page'
import { ModelDetailPage } from '@/features/model-registry/model-detail-page'
import { ModelsPage } from '@/features/model-registry/models-page'
import { ProviderDetailPage } from '@/features/model-registry/provider-detail-page'
import { ProvidersPage } from '@/features/model-registry/providers-page'
import { MembersPage } from '@/features/members/members-page'
import { NotFoundPage } from '@/features/not-found/not-found-page'
import { ProjectChatPage } from '@/features/project-chat/project-chat-page'
import { ProjectLayout } from '@/features/projects/project-layout'
import { ProjectOverviewPage } from '@/features/projects/project-overview-page'
import { SignInErrorPage } from '@/features/session/sign-in-error-page'
import { SignedOutPage } from '@/features/session/signed-out-page'
import { ProjectToolsPage, ToolsPage } from '@/features/tools/tools-page'
import { UserDetailPage } from '@/features/users/user-detail-page'
import { UsersPage } from '@/features/users/users-page'

const handle = (title: string, isPublic = false): RouteHandle => ({ title, isPublic })

// Fixtures show components that have no real screen yet. Vite drops this branch, and the
// fixture module with it, from production builds.
const fixtureRoutes: RouteObject[] = import.meta.env.DEV
  ? [
      {
        path: '__fixtures',
        handle: handle('Component fixtures for long page titles, wide tables, forms, dialogs and status messages', true),
        lazy: async () => ({ Component: (await import('@/fixtures/fixtures-page')).FixturesPage }),
      },
    ]
  : []

export const routes: RouteObject[] = [
  {
    element: <AppShell />,
    children: [
      { index: true, element: <HomePage />, handle: handle('Home') },
      {
        path: 'projects/:projectId',
        element: <ProjectLayout />,
        children: [
          { index: true, element: <ProjectOverviewPage />, handle: handle('Project overview') },
          { path: 'incidents', element: <IncidentsPage />, handle: handle('Incidents') },
          { path: 'incidents/new', element: <NewIncidentPage />, handle: handle('New Incident') },
          { path: 'incidents/:incidentId', element: <IncidentPage />, handle: handle('Incident') },
          { path: 'chat', element: <ProjectChatPage />, handle: handle('Project Chat') },
          { path: 'knowledge', element: <KnowledgePage />, handle: handle('Knowledge') },
          { path: 'knowledge/documents/new', element: <NewDocumentPage />, handle: handle('New Document') },
          { path: 'knowledge/documents/:documentId', element: <DocumentPage />, handle: handle('Document') },
          { path: 'knowledge/documents/:documentId/edit', element: <DocumentEditPage />, handle: handle('Edit Document') },
          {
            path: 'knowledge/documents/:documentId/versions/:versionId',
            element: <DocumentVersionPage />,
            handle: handle('Document Version'),
          },
          { path: 'tools', element: <ProjectToolsPage />, handle: handle('Tools') },
          { path: 'mcp-servers', element: <McpConnectionsPage />, handle: handle('MCP Servers') },
          { path: 'mcp-servers/:connectionId', element: <McpConnectionPage />, handle: handle('MCP server details') },
          { path: 'members', element: <MembersPage />, handle: handle('Members') },
        ],
      },
      { path: 'admin/users', element: <UsersPage />, handle: handle('Users') },
      { path: 'admin/users/:userId', element: <UserDetailPage />, handle: handle('User details') },
      { path: 'admin/projects', element: <AdminProjectsPage />, handle: handle('Projects') },
      { path: 'admin/models', element: <ModelsPage />, handle: handle('Model Registry') },
      { path: 'admin/models/:modelId', element: <ModelDetailPage />, handle: handle('Model details') },
      { path: 'admin/model-providers', element: <ProvidersPage />, handle: handle('Model providers') },
      { path: 'admin/model-providers/:providerId', element: <ProviderDetailPage />, handle: handle('Provider details') },
      { path: 'admin/tools', element: <ToolsPage />, handle: handle('Tools') },
      { path: 'admin/mcp-templates', element: <McpTemplatesPage />, handle: handle('MCP Templates') },
      { path: 'admin/mcp-templates/:templateId', element: <McpTemplatePage />, handle: handle('MCP template details') },
      // Public, so a browser the backend or the identity provider sends here never starts sign-in by itself.
      { path: 'sign-in-error', element: <SignInErrorPage />, handle: handle('Sign-in failed', true) },
      { path: 'signed-out', element: <SignedOutPage />, handle: handle('Signed out', true) },
      ...fixtureRoutes,
      { path: '*', element: <NotFoundPage />, handle: handle('Page not found', true) },
    ],
  },
]
