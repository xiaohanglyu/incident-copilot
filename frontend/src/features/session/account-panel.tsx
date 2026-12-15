import { LogOut } from 'lucide-react'
import { useState } from 'react'
import { toRequestError } from '@/api/request-error'
import { Button } from '@/components/ui/button'
import { CopyButton } from './copy-button'
import { accountLabel } from './profile'
import { useSession, useSessionState } from './session-context'

/** The signed-in account in the sidebar: name, ID to copy, and sign-out. */
export function AccountPanel() {
  const state = useSessionState()
  if (state.status !== 'authenticated') return null
  const { user } = state
  return (
    <div className="flex flex-col gap-2 border-t border-white/10 p-4 text-sm">
      <p className="text-xs text-slate-400">Signed in as</p>
      <p className="font-medium [overflow-wrap:anywhere]" data-testid="account-name">
        {accountLabel(user)}
      </p>
      <div className="flex items-center gap-1 text-xs text-slate-400">
        <span className="min-w-0 font-mono [overflow-wrap:anywhere]">{user.id}</span>
        <span className="text-slate-100">
          <CopyButton value={user.id} label="Copy your user ID" />
        </span>
      </div>
      <SignOutButton
        className="border-white/20 bg-transparent text-slate-100 hover:bg-white/10"
        errorClassName="text-red-300"
      />
    </div>
  )
}

export function SignOutButton({ className, errorClassName = 'text-destructive' }: { className?: string; errorClassName?: string }) {
  const session = useSession()
  const [error, setError] = useState<string | null>(null)
  const [isSigningOut, setSigningOut] = useState(false)

  async function signOut() {
    setError(null)
    setSigningOut(true)
    try {
      await session.logout()
    } catch (caught) {
      const requestError = toRequestError(caught)
      if (requestError.kind !== 'cancelled') setError(`Could not sign out. ${requestError.message} Try again.`)
      setSigningOut(false)
    }
  }

  return (
    <div className="flex flex-col gap-1">
      <Button variant="outline" className={className} disabled={isSigningOut} onClick={() => void signOut()}>
        <LogOut aria-hidden="true" />
        Sign out
      </Button>
      {error && (
        <p role="alert" className={`text-sm [overflow-wrap:anywhere] ${errorClassName}`}>
          {error}
        </p>
      )}
    </div>
  )
}
