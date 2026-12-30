import { describe, expect, it } from 'vitest'
import { emptyContent, validateContent } from './document-draft-form'

const content = { ...emptyContent, title: 'Failover' }
const lines = (count: number, length: number) =>
  Array.from({ length: count }, (_, index) => String(index).padStart(length, '0')).join('\n')

describe('validateContent', () => {
  it('accepts every field at its limit', () => {
    expect(
      validateContent({
        type: 'GENERAL',
        title: 't'.repeat(200),
        description: 'd'.repeat(2_000),
        tags: lines(20, 50),
        body: 'b'.repeat(200_000),
      }),
    ).toEqual({})
  })

  it('names each field past its limit', () => {
    expect(validateContent({ ...content, title: ' ' })).toEqual({ title: 'Enter a title.' })
    expect(validateContent({ ...content, title: 't'.repeat(201) })).toHaveProperty('title')
    expect(validateContent({ ...content, description: 'd'.repeat(2_001) })).toHaveProperty('description')
    expect(validateContent({ ...content, tags: lines(21, 2) })).toEqual({ tags: 'Use 20 tags or fewer.' })
    expect(validateContent({ ...content, tags: lines(1, 51) })).toHaveProperty('tags')
    expect(validateContent({ ...content, body: 'b'.repeat(200_001) })).toHaveProperty('body')
  })
})
