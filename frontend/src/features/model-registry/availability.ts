import type { CredentialStatus, Model, ModelProvider } from './model-registry-api'

const CREDENTIAL_LABELS: Record<CredentialStatus, string> = {
  NOT_REQUIRED: 'Not required',
  CONFIGURED: 'Configured',
  MISSING: 'Missing',
}

export function credentialLabel(status: CredentialStatus): string {
  return CREDENTIAL_LABELS[status]
}

/** Why a provider cannot be used, in the order an admin would fix them. */
export function providerUnavailableReasons(provider: ModelProvider): string[] {
  if (provider.available) return []

  const reasons: string[] = []
  if (!provider.enabled) reasons.push('The provider is disabled.')
  if (provider.credentialStatus === 'MISSING') reasons.push('The provider’s key is missing.')
  return reasons
}

/**
 * Why a model cannot be used. Its provider explains the rest; without the provider the
 * reasons may be incomplete, and say so.
 */
export function modelUnavailableReasons(model: Model, provider: ModelProvider | undefined): string[] {
  if (model.available) return []

  const reasons: string[] = []
  if (!model.enabled) reasons.push('The model is disabled.')
  if (provider) reasons.push(...providerUnavailableReasons(provider))
  else if (model.enabled) reasons.push('Its provider is unavailable.')
  return reasons
}

export function formatTokens(count: number): string {
  return `${count.toLocaleString('en-US')} ${count === 1 ? 'token' : 'tokens'}`
}
