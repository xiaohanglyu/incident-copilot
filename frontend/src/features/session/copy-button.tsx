import { Copy } from 'lucide-react'
import { toast } from 'sonner'
import { Button } from '@/components/ui/button'

/** Copies a value, such as a user ID, and says so. */
export function CopyButton({ value, label }: { value: string; label: string }) {
  async function copy() {
    try {
      await navigator.clipboard.writeText(value)
      toast.success('Copied')
    } catch {
      toast.error('Could not copy. Select the text and copy it instead.')
    }
  }
  return (
    <Button variant="ghost" size="icon" aria-label={label} onClick={() => void copy()} className="size-9">
      <Copy aria-hidden="true" />
    </Button>
  )
}
