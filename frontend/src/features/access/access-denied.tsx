import { ShieldX } from 'lucide-react'
import type { ReactNode } from 'react'
import { Link } from 'react-router'
import { ErrorState, LoadingState } from '@/components/states'
import { Button } from '@/components/ui/button'
import type { Permission } from './grants'
import { useAccess } from './use-access'

export function AccessDenied({ children }: { children?: ReactNode }) {
  return (
    <section role="alert" className="flex max-w-lg flex-col items-start gap-3 rounded-lg border bg-white p-6">
      <div className="flex items-center gap-2">
        <ShieldX aria-hidden="true" className="size-5 text-red-700" />
        <h2 className="text-lg font-semibold">You don't have access to this page</h2>
      </div>
      <p className="text-muted-foreground">
        {children ?? 'Your roles do not include it. Ask an admin or the project owner if you need access.'}
      </p>
      <Button asChild variant="outline">
        <Link to="/">Go to Home</Link>
      </Button>
    </section>
  )
}

/** Shows its children only once the grants are known and include the permission. */
export function RequirePermission({
  permission,
  projectId = null,
  children,
}: {
  permission: Permission
  projectId?: string | null
  children: ReactNode
}) {
  const access = useAccess()
  if (access.status === 'loading') return <LoadingState label="Checking your access…" />
  if (access.status === 'error') {
    return <ErrorState title="We couldn't load your access" error={access.error} onRetry={access.retry} />
  }
  if (!access.can(permission, projectId)) return <AccessDenied />
  return <>{children}</>
}
