import { LogIn } from 'lucide-react'
import type { ReactNode } from 'react'
import { Button } from '@/components/ui/button'
import { SIGN_IN_PATH } from './sign-in'

/** A short message with a link that starts the backend's OIDC sign-in. */
export function SignInPanel({ title, linkLabel, children }: { title: string; linkLabel: string; children?: ReactNode }) {
  return (
    <section className="flex max-w-lg flex-col items-start gap-3 rounded-lg border bg-white p-6">
      <h2 className="text-xl font-semibold">{title}</h2>
      {children && <p className="text-muted-foreground">{children}</p>}
      <Button asChild>
        <a href={SIGN_IN_PATH}>
          <LogIn aria-hidden="true" />
          {linkLabel}
        </a>
      </Button>
    </section>
  )
}
