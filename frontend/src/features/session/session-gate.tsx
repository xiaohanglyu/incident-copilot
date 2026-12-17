import type { ReactNode } from 'react'
import { ErrorState, LoadingState } from '@/components/states'
import { useSession, useSessionState } from './session-context'
import { SignInPanel } from './sign-in-panel'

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
      <SignInPanel title="Sign in to Incident Copilot" linkLabel="Sign in">
        Use your organization account. You come back here once you are signed in.
      </SignInPanel>
    )
  }
  if (state.status === 'expired') {
    return (
      <SignInPanel title="Your session has expired" linkLabel="Sign in">
        For your security, you were signed out. Sign in again to continue where you left off.
      </SignInPanel>
    )
  }
  return <>{children}</>
}
