import { LogIn } from 'lucide-react'
import type { ReactNode } from 'react'
import { ErrorState, LoadingState } from '@/components/states'
import { Button } from '@/components/ui/button'
import { useSession, useSessionState } from './session-context'
import { SIGN_IN_PATH } from './sign-in'

/** Shows its children to a signed-in user, and what to do next to anyone else. */
export function SessionGate({ children }: { children: ReactNode }) {
  const session = useSession()
  const state = useSessionState()

  if (state.status === 'loading') return <LoadingState label="Checking your session…" />
  if (state.status === 'unavailable') {
    return (
      <ErrorState
        title="We couldn't check your session"
        error={state.error}
        onRetry={() => void session.load()}
      />
    )
  }
  if (state.status === 'signed-out') {
    return (
      <SignInPanel title="Sign in to Incident Copilot">
        Use your organization account. You come back here once you are signed in.
      </SignInPanel>
    )
  }
  if (state.status === 'expired') {
    return (
      <SignInPanel title="Your session has expired">
        For your security, you were signed out. Sign in again to continue where you left off.
      </SignInPanel>
    )
  }
  return <>{children}</>
}

function SignInPanel({ title, children }: { title: string; children: ReactNode }) {
  return (
    <section className="flex max-w-lg flex-col items-start gap-3 rounded-lg border bg-white p-6">
      <h2 className="text-xl font-semibold">{title}</h2>
      <p className="text-muted-foreground">{children}</p>
      <Button asChild>
        <a href={SIGN_IN_PATH}>
          <LogIn aria-hidden="true" />
          Sign in
        </a>
      </Button>
    </section>
  )
}
