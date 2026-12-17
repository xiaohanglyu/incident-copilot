import { SignInPanel } from './sign-in-panel'

/** Where the identity provider sends the browser after logout. Visiting it signs nobody out. */
export function SignedOutPage() {
  return <SignInPanel title="You are signed out" linkLabel="Sign in again" />
}
