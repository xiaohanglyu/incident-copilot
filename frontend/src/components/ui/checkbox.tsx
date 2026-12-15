import * as React from 'react'
import { cn } from '@/lib/utils'

// A native checkbox: labels, keyboards and touch work without extra code.
function Checkbox({ className, ...props }: Omit<React.ComponentProps<'input'>, 'type'>) {
  return (
    <input
      type="checkbox"
      data-slot="checkbox"
      className={cn('size-5 shrink-0 rounded border-input accent-indigo-600 focus-visible:ring-2 focus-visible:ring-ring', className)}
      {...props}
    />
  )
}

export { Checkbox }
