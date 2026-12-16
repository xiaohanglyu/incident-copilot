import type { ReactNode } from 'react'
import { Link, NavLink } from 'react-router'
import { StatusBadge } from '@/components/status-badge'
import { cn } from '@/lib/utils'
import { credentialLabel } from './availability'
import { providerPath, type CredentialStatus, type ModelProvider } from './model-registry-api'

/** Switches between the two registry lists. */
export function RegistryTabs() {
  const tab = ({ isActive }: { isActive: boolean }) =>
    cn(
      'rounded-md px-3 py-2 text-sm font-medium outline-none focus-visible:ring-2 focus-visible:ring-ring',
      isActive ? 'bg-white shadow-sm' : 'text-muted-foreground hover:text-foreground',
    )
  return (
    <nav aria-label="Model Registry" className="flex w-fit gap-1 rounded-lg bg-slate-100 p-1">
      <NavLink to="/admin/models" end className={tab}>
        Models
      </NavLink>
      <NavLink to="/admin/model-providers" end className={tab}>
        Providers
      </NavLink>
    </nav>
  )
}

export function AvailabilityBadge({ isAvailable }: { isAvailable: boolean }) {
  return isAvailable ? (
    <StatusBadge tone="success">Available</StatusBadge>
  ) : (
    <StatusBadge tone="warning">Unavailable</StatusBadge>
  )
}

/** Next to an Available badge: it comes from the configuration, not from contacting the provider. */
export function AvailabilityNote() {
  return (
    <p className="text-sm text-muted-foreground">
      Based on configuration only. Test the connection to check that it can be reached.
    </p>
  )
}

export function ReadOnlyNote() {
  return (
    <p className="text-sm text-muted-foreground">
      Read-only. Providers and models come from the backend configuration and change when it restarts.
    </p>
  )
}

export function ProviderLink({ providerId, provider }: { providerId: string; provider: ModelProvider | undefined }) {
  return (
    <Link className="text-primary underline-offset-4 hover:underline" to={providerPath(providerId)}>
      {provider?.name ?? providerId}
    </Link>
  )
}

export function CredentialBadge({ status }: { status: CredentialStatus }) {
  const tone = status === 'MISSING' ? 'danger' : status === 'CONFIGURED' ? 'success' : 'neutral'
  return <StatusBadge tone={tone}>{credentialLabel(status)}</StatusBadge>
}

export function Field({ label, mono = false, children }: { label: string; mono?: boolean; children: ReactNode }) {
  return (
    <>
      <dt className="text-muted-foreground">{label}</dt>
      <dd className={mono ? 'font-mono [overflow-wrap:anywhere]' : '[overflow-wrap:anywhere]'}>{children}</dd>
    </>
  )
}
