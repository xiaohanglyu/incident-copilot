import { createContext, useContext, useSyncExternalStore, type ReactNode } from 'react'
import type { UserProfile } from './profile'
import type { Session, SessionState } from './session'

const SessionContext = createContext<Session | null>(null)

export function SessionProvider({ session, children }: { session: Session; children: ReactNode }) {
  return <SessionContext value={session}>{children}</SessionContext>
}

export function useSession(): Session {
  const session = useContext(SessionContext)
  if (!session) throw new Error('useSession needs a SessionProvider')
  return session
}

export function useSessionState(): SessionState {
  const session = useSession()
  return useSyncExternalStore(session.subscribe, session.getState)
}

/** The signed-in user. Use only below a {@link SessionGate}. */
export function useCurrentUser(): UserProfile {
  const state = useSessionState()
  if (state.status !== 'authenticated') throw new Error('useCurrentUser needs a signed-in user')
  return state.user
}

/** Cache keys for one user's data. Signing out clears them all. */
export function userQueryKey(userId: string, ...parts: unknown[]) {
  return ['user', userId, ...parts] as const
}
