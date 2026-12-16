import { describe, expect, it } from 'vitest'
import { formatTokens, modelUnavailableReasons, providerUnavailableReasons } from './availability'
import type { Model, ModelProvider } from './model-registry-api'

const provider = (overrides: Partial<ModelProvider> = {}): ModelProvider => ({
  id: 'primary',
  name: 'Primary',
  type: 'OPENAI_COMPATIBLE',
  enabled: true,
  credentialStatus: 'CONFIGURED',
  available: true,
  ...overrides,
})

const model = (overrides: Partial<Model> = {}): Model => ({
  id: 'primary-chat',
  providerId: 'primary',
  name: 'example-chat',
  displayName: 'Example Chat',
  contextWindow: 131072,
  maxOutputTokens: 8192,
  tokenizer: 'example-tokenizer',
  enabled: true,
  available: true,
  ...overrides,
})

describe('availability reasons', () => {
  it('gives no reason for an available model', () => {
    expect(modelUnavailableReasons(model(), provider())).toEqual([])
  })

  it('explains a disabled model', () => {
    expect(modelUnavailableReasons(model({ enabled: false, available: false }), provider())).toEqual([
      'The model is disabled.',
    ])
  })

  it('explains a disabled provider and a missing key, together', () => {
    const broken = provider({ enabled: false, credentialStatus: 'MISSING', available: false })

    expect(providerUnavailableReasons(broken)).toEqual(['The provider is disabled.', 'The provider’s key is missing.'])
    expect(modelUnavailableReasons(model({ available: false }), broken)).toEqual([
      'The provider is disabled.',
      'The provider’s key is missing.',
    ])
  })

  it('treats a keyless provider as needing nothing', () => {
    expect(providerUnavailableReasons(provider({ credentialStatus: 'NOT_REQUIRED' }))).toEqual([])
  })

  it('says only that the provider is unavailable when the provider could not be loaded', () => {
    expect(modelUnavailableReasons(model({ available: false }), undefined)).toEqual(['Its provider is unavailable.'])
  })
})

describe('formatTokens', () => {
  it('groups thousands and counts one token in the singular', () => {
    expect(formatTokens(131072)).toBe('131,072 tokens')
    expect(formatTokens(1)).toBe('1 token')
  })
})
