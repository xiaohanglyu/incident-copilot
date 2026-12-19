import { describe, expect, it } from 'vitest'
import { ApiClient } from '@/api/api-client'
import { apiError, page, testBackend } from '@/test/test-backend'
import { fetchAllPages, grantsInProject, hasPermission, loadGrants, type PermissionGrant } from './grants'

const PROJECT_A = 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa'
const PROJECT_B = 'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb'

function stakeholderGrants(count: number, projectId: string): PermissionGrant[] {
  return Array.from({ length: count }, (_, index) => ({ permission: `PERMISSION_${index}`, scope: 'PROJECT', projectId }))
}

describe('loadGrants', () => {
  it('reads every page, so a grant on page two counts in its project only', async () => {
    const onPageTwo: PermissionGrant = { permission: 'MANAGE_PROJECT_MEMBERS', scope: 'PROJECT', projectId: PROJECT_B }
    const permissions = [...stakeholderGrants(100, PROJECT_A), onPageTwo]
    const backend = testBackend({ grants: { roles: [], permissions } })

    const grants = await loadGrants(new ApiClient(backend.fetch))

    expect(backend.calls('GET', '/api/v1/me/permissions')).toHaveLength(2)
    expect(grants.permissions).toHaveLength(101)
    expect(hasPermission(grants, 'MANAGE_PROJECT_MEMBERS', PROJECT_B)).toBe(true)
    expect(hasPermission(grants, 'MANAGE_PROJECT_MEMBERS', PROJECT_A)).toBe(false)
    expect(hasPermission(grants, 'MANAGE_PROJECT_MEMBERS', null)).toBe(false)
  })

  it('fails as a whole when a later page fails, granting nothing', async () => {
    const permissions = stakeholderGrants(150, PROJECT_A)
    const backend = testBackend({
      handlers: {
        'GET /api/v1/me/permissions': ({ search }) =>
          search.get('page') === '1' ? apiError(503, 'SERVICE_UNAVAILABLE') : page(permissions, search),
      },
    })

    await expect(loadGrants(new ApiClient(backend.fetch))).rejects.toMatchObject({ status: 503 })
  })

  it('rejects a response that never reaches its last page', async () => {
    const endless = () => Promise.resolve({ content: [1], page: 0, size: 1, totalElements: 1e9, totalPages: 1e9 })

    await expect(fetchAllPages(endless)).rejects.toMatchObject({ kind: 'invalid-response' })
  })
})

describe('grantsInProject', () => {
  it('keeps global grants and this project’s grants, never another project’s', () => {
    const grants = {
      roles: [
        { role: 'ADMIN', projectId: null },
        { role: 'PROJECT_OWNER', projectId: PROJECT_A },
        { role: 'STAKEHOLDER', projectId: PROJECT_B },
      ],
      permissions: [],
    }

    expect(grantsInProject(grants, PROJECT_B).roles.map((grant) => grant.role)).toEqual(['ADMIN', 'STAKEHOLDER'])
    expect(grantsInProject(grants, null).roles.map((grant) => grant.role)).toEqual(['ADMIN'])
  })
})
