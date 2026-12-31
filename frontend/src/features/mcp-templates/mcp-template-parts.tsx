import type { ReactNode } from 'react'
import { toRequestError } from '@/api/request-error'
import { StatusBadge } from '@/components/status-badge'
import { Button } from '@/components/ui/button'
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from '@/components/ui/dialog'
import { describeError } from '@/features/access/error-messages'
import { authenticationLabel, transportLabel, type McpTemplateVersion } from './mcp-template-api'

export function TemplateStatusBadge({ enabled }: { enabled: boolean }) {
  return enabled ? <StatusBadge tone="success">Enabled</StatusBadge> : <StatusBadge tone="neutral">Disabled</StatusBadge>
}

/** A failed change, with the request ID to quote and an optional way out. */
export function ChangeError({ error, children }: { error: unknown; children?: ReactNode }) {
  const { requestId } = toRequestError(error)
  return (
    <div role="alert" className="flex flex-col items-start gap-2 text-sm [overflow-wrap:anywhere] text-destructive">
      <p>{describeError(error)}</p>
      {requestId && <p className="text-xs">Request ID: {requestId}</p>}
      {children}
    </div>
  )
}

/** One version's settings, read-only. */
export function VersionSettings({ version }: { version: McpTemplateVersion }) {
  return (
    <dl className="grid min-w-0 gap-x-6 gap-y-2 text-sm sm:grid-cols-[auto_1fr]">
      <dt className="text-muted-foreground">Description</dt>
      <dd className="whitespace-pre-wrap [overflow-wrap:anywhere]">{version.description ?? '—'}</dd>
      <dt className="text-muted-foreground">Transport</dt>
      <dd>{transportLabel(version.transport)}</dd>
      <dt className="text-muted-foreground">Default server URL</dt>
      <dd className="font-mono [overflow-wrap:anywhere]">{version.defaultUrl ?? '—'}</dd>
      <dt className="text-muted-foreground">Authentication</dt>
      <dd>{authenticationLabel(version.authenticationType)}</dd>
      <dt className="text-muted-foreground">Headers</dt>
      <dd className="min-w-0">
        {version.headers.length === 0 ? (
          'None'
        ) : (
          <ul className="flex flex-col gap-1">
            {version.headers.map((header) => (
              <li key={header.name} className="[overflow-wrap:anywhere]">
                <span className="font-mono">{header.name}</span>{' '}
                <span className="text-muted-foreground">
                  {header.isSecret ? 'secret, entered by each project' : header.defaultValue ? `default ${header.defaultValue}` : 'no default'}
                </span>
              </li>
            ))}
          </ul>
        )}
      </dd>
    </dl>
  )
}

/** Asks before a change. It stays open while the change is sent, so its outcome is always shown. */
export function ConfirmDialog({
  title,
  description,
  verb,
  isDestructive,
  isPending,
  error,
  onConfirm,
  onClose,
}: {
  title: string
  description: string
  verb: string
  isDestructive: boolean
  isPending: boolean
  error: unknown
  onConfirm: () => void
  onClose: () => void
}) {
  return (
    <Dialog open onOpenChange={(open) => !open && !isPending && onClose()}>
      <DialogContent>
        <DialogHeader>
          <DialogTitle className="[overflow-wrap:anywhere]">{title}</DialogTitle>
          <DialogDescription>{description}</DialogDescription>
        </DialogHeader>
        {error !== null && <ChangeError error={error} />}
        <DialogFooter>
          <Button variant="outline" disabled={isPending} onClick={onClose}>
            Cancel
          </Button>
          <Button variant={isDestructive ? 'destructive' : 'default'} disabled={isPending} onClick={onConfirm}>
            {verb}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  )
}
