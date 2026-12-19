import { Link } from 'react-router'
import { Button } from '@/components/ui/button'

export function NotFoundPage() {
  return (
    <section className="flex max-w-2xl flex-col items-start gap-3">
      <h2 className="text-2xl font-semibold">We couldn't find that page</h2>
      <p className="text-muted-foreground">The address may be mistyped, or the page may have moved.</p>
      <Button asChild>
        <Link to="/">Go to Home</Link>
      </Button>
    </section>
  )
}
