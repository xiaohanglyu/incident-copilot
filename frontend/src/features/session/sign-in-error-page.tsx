import { SignInPanel } from './sign-in-panel'

/** Where the backend sends a failed or cancelled sign-in. It never shows the provider's reason. */
export function SignInErrorPage() {
  return (
    <SignInPanel title="Sign-in did not complete" linkLabel="Try signing in again">
      The sign-in was cancelled or could not be verified. Nothing was changed.
    </SignInPanel>
  )
}
