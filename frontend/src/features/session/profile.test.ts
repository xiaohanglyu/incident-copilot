import { describe, expect, it } from 'vitest'
import { accountLabel } from './profile'

describe('accountLabel', () => {
  const id = '11111111-1111-4111-8111-111111111111'

  it('uses the display name first', () => {
    expect(accountLabel({ id, displayName: 'Alice Chen', email: 'alice@example.com' })).toBe('Alice Chen')
  })

  it('falls back to the email when the name is missing or blank', () => {
    expect(accountLabel({ id, displayName: null, email: 'alice@example.com' })).toBe('alice@example.com')
    expect(accountLabel({ id, displayName: '   ', email: 'alice@example.com' })).toBe('alice@example.com')
  })

  it('falls back to the user ID when both are missing', () => {
    expect(accountLabel({ id, displayName: null, email: null })).toBe(id)
    expect(accountLabel({ id, displayName: '', email: ' ' })).toBe(id)
  })
})
