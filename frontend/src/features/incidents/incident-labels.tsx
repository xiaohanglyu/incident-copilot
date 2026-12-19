import { StatusBadge, type StatusTone } from '@/components/status-badge'
import type { IncidentEvent, IncidentStatus, Severity, TransitionName, UserReference } from './incident-api'

const STATUS: Record<IncidentStatus, { label: string; tone: StatusTone }> = {
  OPEN: { label: 'Open', tone: 'info' },
  INVESTIGATING: { label: 'Investigating', tone: 'warning' },
  RESOLVED: { label: 'Resolved', tone: 'success' },
  CLOSED: { label: 'Closed', tone: 'neutral' },
  CANCELLED: { label: 'Cancelled', tone: 'neutral' },
}

const SEVERITY: Record<Severity, { label: string; meaning: string; tone: StatusTone }> = {
  SEV1: { label: 'SEV1', meaning: 'Critical: a core function is down for most users', tone: 'danger' },
  SEV2: { label: 'SEV2', meaning: 'Major: a key function is degraded for many users', tone: 'warning' },
  SEV3: { label: 'SEV3', meaning: 'Minor: part of the service is degraded, or a few users', tone: 'info' },
  SEV4: { label: 'SEV4', meaning: 'Low: little or no user impact', tone: 'neutral' },
}

export const TRANSITION_LABELS: Record<TransitionName, string> = {
  START_INVESTIGATION: 'Start Investigation',
  CONFIRM_RESOLUTION: 'Confirm Resolution',
  REOPEN: 'Reopen',
  CLOSE: 'Close',
  CANCEL: 'Cancel Incident',
}

export function statusLabel(status: IncidentStatus) {
  return STATUS[status].label
}

export function severityMeaning(severity: Severity) {
  return `${SEVERITY[severity].label}: ${SEVERITY[severity].meaning}`
}

/** Status in words and color. */
export function IncidentStatusBadge({ status }: { status: IncidentStatus }) {
  return <StatusBadge tone={STATUS[status].tone}>{STATUS[status].label}</StatusBadge>
}

/** Severity in words and color; the meaning is in the tooltip and for screen readers. */
export function SeverityBadge({ severity }: { severity: Severity }) {
  return (
    <span title={SEVERITY[severity].meaning}>
      <StatusBadge tone={SEVERITY[severity].tone}>
        {SEVERITY[severity].label}
        <span className="sr-only">, {SEVERITY[severity].meaning}</span>
      </StatusBadge>
    </span>
  )
}

export function userLabel(user: UserReference) {
  return user.displayName?.trim() || user.id
}

/** One line saying what an event recorded. */
export function describeEvent(event: IncidentEvent) {
  if (event.eventType === 'CREATED') return 'Reported the incident'
  if (event.eventType === 'DETAILS_UPDATED') return 'Updated the details'
  return `Changed status from ${statusLabel(event.previousStatus!)} to ${statusLabel(event.newStatus!)}`
}

export function formatDateTime(value: string | null) {
  if (!value) return 'Unknown'
  const date = new Date(value)
  return Number.isNaN(date.getTime()) ? value : date.toLocaleString()
}

/** Why an action is unavailable, in words. */
export function blockerMessage(blockedBy: string) {
  if (blockedBy === 'POSTMORTEM_REVIEW_REQUIRED') {
    return 'Close is available once the postmortem for this resolution has been reviewed.'
  }
  return 'This action is not available yet.'
}
