import type { Requester } from '@/api/api-client'
import { asObject, invalidResponse, pageOf, requiredString, type Decoder } from '@/api/decoders'
import { MAX_PAGE_SIZE, pageSearchParams } from '@/api/pagination'
import { fetchAllPages } from '@/features/access/grants'
import { userQueryKey } from '@/features/session/session-context'

export const CREDENTIAL_STATUSES = ['NOT_REQUIRED', 'CONFIGURED', 'MISSING'] as const
export type CredentialStatus = (typeof CREDENTIAL_STATUSES)[number]

/** A configured provider. The API never returns its endpoint or key. */
export type ModelProvider = {
  id: string
  name: string
  type: string
  enabled: boolean
  credentialStatus: CredentialStatus
  available: boolean
}

export type Model = {
  id: string
  providerId: string
  /** The identifier sent to the provider. */
  name: string
  displayName: string
  contextWindow: number
  maxOutputTokens: number
  tokenizer: string
  enabled: boolean
  available: boolean
}

function requiredBoolean(object: Record<string, unknown>, key: string): boolean {
  const value = object[key]
  if (typeof value !== 'boolean') throw invalidResponse(key)
  return value
}

function positiveInteger(object: Record<string, unknown>, key: string): number {
  const value = object[key]
  if (typeof value !== 'number' || !Number.isInteger(value) || value < 1) throw invalidResponse(key)
  return value
}

function decodeCredentialStatus(value: string): CredentialStatus {
  if (!(CREDENTIAL_STATUSES as readonly string[]).includes(value)) throw invalidResponse('credentialStatus')
  return value as CredentialStatus
}

export const decodeProvider: Decoder<ModelProvider> = (json) => {
  const object = asObject(json, 'provider')
  return {
    id: requiredString(object, 'id'),
    name: requiredString(object, 'name'),
    type: requiredString(object, 'type'),
    enabled: requiredBoolean(object, 'enabled'),
    credentialStatus: decodeCredentialStatus(requiredString(object, 'credentialStatus')),
    available: requiredBoolean(object, 'available'),
  }
}

export const decodeModel: Decoder<Model> = (json) => {
  const object = asObject(json, 'model')
  return {
    id: requiredString(object, 'id'),
    providerId: requiredString(object, 'providerId'),
    name: requiredString(object, 'name'),
    displayName: requiredString(object, 'displayName'),
    contextWindow: positiveInteger(object, 'contextWindow'),
    maxOutputTokens: positiveInteger(object, 'maxOutputTokens'),
    tokenizer: requiredString(object, 'tokenizer'),
    enabled: requiredBoolean(object, 'enabled'),
    available: requiredBoolean(object, 'available'),
  }
}

export const modelRegistryKeys = {
  providers: (me: string, page: number, size: number) => userQueryKey(me, 'model-registry', 'providers', { page, size }),
  allProviders: (me: string) => userQueryKey(me, 'model-registry', 'providers', 'all'),
  provider: (me: string, providerId: string) => userQueryKey(me, 'model-registry', 'provider', providerId),
  models: (me: string, providerId: string | undefined, page: number, size: number) =>
    userQueryKey(me, 'model-registry', 'models', { providerId: providerId ?? null, page, size }),
  model: (me: string, modelId: string) => userQueryKey(me, 'model-registry', 'model', modelId),
}

export function fetchProviders(requester: Requester, page: number, size: number, signal?: AbortSignal) {
  return requester.request(`/api/v1/model-providers?${pageSearchParams({ page, size })}`, {
    signal,
    decode: pageOf(decodeProvider),
  })
}

/** Every provider, for the filter and to explain why a model is unavailable. */
export function fetchAllProviders(requester: Requester, signal?: AbortSignal) {
  return fetchAllPages((page) => fetchProviders(requester, page, MAX_PAGE_SIZE, signal))
}

export function fetchProvider(requester: Requester, providerId: string, signal?: AbortSignal) {
  return requester.request(`/api/v1/model-providers/${encodeURIComponent(providerId)}`, { signal, decode: decodeProvider })
}

export function fetchModels(
  requester: Requester,
  providerId: string | undefined,
  page: number,
  size: number,
  signal?: AbortSignal,
) {
  return requester.request(`/api/v1/models?${pageSearchParams({ page, size }, { providerId })}`, {
    signal,
    decode: pageOf(decodeModel),
  })
}

export function fetchModel(requester: Requester, modelId: string, signal?: AbortSignal) {
  return requester.request(`/api/v1/models/${encodeURIComponent(modelId)}`, { signal, decode: decodeModel })
}

export const modelPath = (modelId: string) => `/admin/models/${encodeURIComponent(modelId)}`
export const providerPath = (providerId: string) => `/admin/model-providers/${encodeURIComponent(providerId)}`
