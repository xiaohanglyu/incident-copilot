import { describe, expect, it } from 'vitest'
import type { Access } from '@/features/access/use-access'
import { hasPermission, type Grants } from '@/features/access/grants'
import { adminGrants, ownerOf } from '@/test/test-backend'
import { navigationSections } from './navigation'

const PROJECT = 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa'

function ready(grants: Grants): Access {
  return { status: 'ready', grants, can: (permission, projectId = null) => hasPermission(grants, permission, projectId) }
}

const labels = (access: Access | null, projectId: string | null, isProjectActive = false) =>
  navigationSections(access, projectId, isProjectActive).map((section) => `${section.label}: ${section.items.map((item) => item.label).join(', ')}`)

describe('navigationSections', () => {
  it('shows only Home while access is unknown', () => {
    expect(labels({ status: 'loading', can: () => false }, PROJECT)).toEqual(['Main: Home'])
    expect(labels(null, null)).toEqual(['Main: Home'])
  })

  it('shows an owner the project pages and no administration', () => {
    expect(labels(ready(ownerOf(PROJECT)), PROJECT)).toEqual(['Main: Home', 'Project: Overview, Members'])
  })

  it('adds Project Chat once the project is known to be active', () => {
    expect(labels(ready(ownerOf(PROJECT)), PROJECT, true)).toEqual(['Main: Home', 'Project: Overview, Project Chat, Members'])
    expect(labels(ready(adminGrants), PROJECT, true)).toContainEqual('Project: Overview, Project Chat, Members')
    expect(labels(ready(adminGrants), PROJECT, false)).toContainEqual('Project: Overview, Members')
  })

  it('adds Incidents for anyone who may view incidents in the project, active or not', () => {
    const incidentReader: Grants = {
      roles: [{ role: 'ON_CALL_ENGINEER', projectId: PROJECT }],
      permissions: ['VIEW_PROJECT', 'VIEW_INCIDENT'].map((permission) => ({ permission, scope: 'PROJECT', projectId: PROJECT })),
    }

    expect(labels(ready(incidentReader), PROJECT, true)).toEqual(['Main: Home', 'Project: Overview, Incidents, Project Chat'])
    expect(labels(ready(incidentReader), PROJECT, false)).toEqual(['Main: Home', 'Project: Overview, Incidents'])
    expect(labels(ready(incidentReader), 'another-project', true)).toEqual(['Main: Home'])
  })

  it('adds Knowledge for those who read the project’s documents', () => {
    const documentReader: Grants = {
      roles: [{ role: 'ON_CALL_ENGINEER', projectId: PROJECT }],
      permissions: ['VIEW_PROJECT', 'VIEW_DOCUMENTS'].map((permission) => ({ permission, scope: 'PROJECT', projectId: PROJECT })),
    }

    expect(labels(ready(documentReader), PROJECT)).toEqual(['Main: Home', 'Project: Overview, Knowledge'])
    expect(labels(ready(documentReader), 'another-project')).toEqual(['Main: Home'])
  })

  it('shows nothing of a project the user has no grant in', () => {
    expect(labels(ready(ownerOf(PROJECT)), 'another-project', true)).toEqual(['Main: Home'])
  })

  it('keeps administration in its own section', () => {
    expect(labels(ready(adminGrants), null)).toEqual(['Main: Home', 'Administration: Users, Projects, Model Registry'])
  })

  it('shows MCP Templates to those who manage tool integrations', () => {
    const integrationAdmin: Grants = {
      roles: adminGrants.roles,
      permissions: [...adminGrants.permissions, { permission: 'MANAGE_TOOL_INTEGRATIONS', scope: 'ALL', projectId: null }],
    }

    expect(labels(ready(integrationAdmin), null)).toContainEqual('Administration: Users, Projects, Model Registry, MCP Templates')
    expect(labels(ready(adminGrants), null)).not.toContainEqual(expect.stringContaining('MCP Templates'))
  })

  it('shows MCP Servers to those who manage the project’s connections', () => {
    const connectionOwner: Grants = {
      roles: ownerOf(PROJECT).roles,
      permissions: [...ownerOf(PROJECT).permissions, { permission: 'MANAGE_MCP_CONNECTIONS', scope: 'PROJECT', projectId: PROJECT }],
    }

    expect(labels(ready(connectionOwner), PROJECT)).toEqual(['Main: Home', 'Project: Overview, MCP Servers, Members'])
    expect(labels(ready(connectionOwner), 'another-project')).toEqual(['Main: Home'])
    expect(labels(ready(ownerOf(PROJECT)), PROJECT)).toEqual(['Main: Home', 'Project: Overview, Members'])
  })

  it('shows project Tools to those who may view the project’s tools, and global Tools to tool admins', () => {
    const grant = (permission: string, scope: string, projectId: string | null) => ({ permission, scope, projectId })
    const toolViewer: Grants = {
      roles: [{ role: 'ON_CALL_ENGINEER', projectId: PROJECT }],
      permissions: [grant('VIEW_PROJECT', 'PROJECT', PROJECT), grant('VIEW_PROJECT_TOOLS', 'PROJECT', PROJECT)],
    }
    const toolAdmin: Grants = {
      roles: adminGrants.roles,
      permissions: [...adminGrants.permissions, grant('VIEW_TOOL_REGISTRY', 'ALL', null), grant('VIEW_PROJECT_TOOLS', 'ALL', null)],
    }

    expect(labels(ready(toolViewer), PROJECT)).toEqual(['Main: Home', 'Project: Overview, Tools'])
    expect(labels(ready(toolViewer), 'another-project')).toEqual(['Main: Home'])
    expect(labels(ready(toolAdmin), PROJECT)).toEqual([
      'Main: Home',
      'Project: Overview, Tools, Members',
      'Administration: Users, Projects, Model Registry, Tools',
    ])
  })
})
