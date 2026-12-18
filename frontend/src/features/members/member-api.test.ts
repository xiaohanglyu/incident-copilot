import { describe, expect, it } from 'vitest'
import { ApiClient } from '@/api/api-client'
import { createQueryClient, listQueryKey, listQueryOptions } from '@/api/queries'
import { fakeFetch, json } from '@/test/fake-fetch'
import { memberKeys, memberList } from './member-api'

const ALICE = 'alice'
const BOB = 'bob'
const PROJECT_A = 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa'
const PROJECT_B = 'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb'

const member = (displayName: string) => ({ userId: displayName, displayName, email: `${displayName}@example.com`, status: 'ACTIVE', roles: ['STAKEHOLDER'] })
const membersPage = (names: string[], pageNumber = 0) =>
  json({ content: names.map(member), page: pageNumber, size: 10, totalElements: 20, totalPages: 2 })
const membersPath = (projectId: string) => `/api/v1/projects/${projectId}/members`

describe('member list cache', () => {
  it('never lets another user or project reuse a cached member page', async () => {
    const { fetch, callsTo } = fakeFetch({
      [membersPath(PROJECT_A)]: [membersPage(['ann']), membersPage(['ann-for-bob'])],
      [membersPath(PROJECT_B)]: [membersPage(['ben'])],
    })
    const client = new ApiClient(fetch)
    const queryClient = createQueryClient()
    const fetchFresh = (userId: string, projectId: string) =>
      queryClient.fetchQuery({ ...listQueryOptions(client, memberList(userId, projectId)), staleTime: Infinity })

    await fetchFresh(ALICE, PROJECT_A)
    const otherProject = await fetchFresh(ALICE, PROJECT_B)
    const otherUser = await fetchFresh(BOB, PROJECT_A)

    expect(otherProject.content.map((item) => item.displayName)).toEqual(['ben'])
    expect(otherUser.content.map((item) => item.displayName)).toEqual(['ann-for-bob'])
    expect(callsTo(membersPath(PROJECT_A))).toHaveLength(2)
    expect(callsTo(membersPath(PROJECT_B))).toHaveLength(1)
  })

  it('invalidates every page of the changed project and leaves other projects alone', async () => {
    const { fetch } = fakeFetch({
      [membersPath(PROJECT_A)]: [membersPage(['ann']), membersPage(['amy'], 1)],
      [membersPath(PROJECT_B)]: [membersPage(['ben'])],
    })
    const client = new ApiClient(fetch)
    const queryClient = createQueryClient()
    await queryClient.fetchQuery(listQueryOptions(client, memberList(ALICE, PROJECT_A), { page: 0 }))
    await queryClient.fetchQuery(listQueryOptions(client, memberList(ALICE, PROJECT_A), { page: 1 }))
    await queryClient.fetchQuery(listQueryOptions(client, memberList(ALICE, PROJECT_B), { page: 0 }))

    await queryClient.invalidateQueries({ queryKey: memberKeys.lists(ALICE, PROJECT_A), refetchType: 'none' })

    const isInvalidated = (projectId: string, page: number) =>
      queryClient.getQueryState(listQueryKey(memberKeys.lists(ALICE, projectId), { page }))?.isInvalidated
    expect(isInvalidated(PROJECT_A, 0)).toBe(true)
    expect(isInvalidated(PROJECT_A, 1)).toBe(true)
    expect(isInvalidated(PROJECT_B, 0)).toBe(false)
  })
})
