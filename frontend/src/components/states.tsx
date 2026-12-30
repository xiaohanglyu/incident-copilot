import { CircleAlert, Inbox, LoaderCircle, RotateCw } from 'lucide-react'
import type { ReactNode } from 'react'
import type { RequestError } from '@/api/request-error'
import { Button } from '@/components/ui/button'

export function LoadingState({ label = 'Loading…' }: { label?: string }) {
  return (
    <div role="status" className="flex items-center gap-2 rounded-lg border bg-white p-6 text-sm text-muted-foreground">
      <LoaderCircle aria-hidden="true" className="size-4 animate-spin" />
      {label}
    </div>
  )
}

export function EmptyState({ title, children }: { title: string; children?: ReactNode }) {
  return (
    <div className="flex flex-col items-center gap-2 rounded-lg border border-dashed bg-white p-8 text-center">
      <Inbox aria-hidden="true" className="size-6 text-muted-foreground" />
      <p className="font-medium">{title}</p>
      {children && <div className="text-sm break-words text-muted-foreground">{children}</div>}
    </div>
  )
}

/** Shows what failed and the request ID to quote. Offers a retry when one can help. */
export function ErrorState({
  error,
  title = 'Something went wrong',
  onRetry,
}: {
  error: Pick<RequestError, 'message' | 'requestId'>
  title?: string
  onRetry?: () => void
}) {
  return (
    <div role="alert" className="flex flex-col gap-3 rounded-lg border border-red-300 bg-red-50 p-4 text-red-900">
      <div className="flex items-start gap-2">
        <CircleAlert aria-hidden="true" className="mt-0.5 size-4 shrink-0" />
        <div className="min-w-0">
          <p className="font-medium">{title}</p>
          <p className="text-sm [overflow-wrap:anywhere]">{error.message}</p>
          {error.requestId && (
            <p className="mt-1 text-xs [overflow-wrap:anywhere]">
              Request ID: <span className="font-mono">{error.requestId}</span>
            </p>
          )}
        </div>
      </div>
      {onRetry && (
        <Button variant="outline" size="sm" className="self-start" onClick={onRetry}>
          <RotateCw aria-hidden="true" />
          Try again
        </Button>
      )}
    </div>
  )
}

/** What the server answered, for a form or dialog that shows its own alert. */
export function ServerError({ message, requestId }: { message: string; requestId?: string }) {
  return (
    <>
      <p>{message}</p>
      {requestId && (
        <p className="text-xs">
          Request ID: <span className="font-mono">{requestId}</span>
        </p>
      )}
    </>
  )
}
