import { describe, expect, it } from 'vitest'
import { normalizePageRequest, pageSearchParams } from './pagination'

describe('normalizePageRequest', () => {
  it.each([
    [undefined, undefined, 0, 10],
    [0, 1, 0, 1],
    [3, 10, 3, 10],
    [0, 100, 0, 100],
    [0, 101, 0, 100],
    [0, 0, 0, 10],
    [-1, -5, 0, 10],
    [1.5, 2.5, 0, 10],
  ])('page %s, size %s becomes page %s, size %s', (page, size, expectedPage, expectedSize) => {
    expect(normalizePageRequest(page, size)).toEqual({ page: expectedPage, size: expectedSize })
  })
})

describe('pageSearchParams', () => {
  it('adds filters that have a value', () => {
    expect(pageSearchParams({ page: 2, size: 10 }, { status: 'ACTIVE', email: '', role: undefined })).toBe(
      'page=2&size=10&status=ACTIVE',
    )
  })
})
