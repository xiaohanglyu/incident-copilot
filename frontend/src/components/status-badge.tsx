import { CircleAlert, CircleCheck, CircleMinus, CircleX, Info } from 'lucide-react'
import type { ReactNode } from 'react'
import { Badge } from '@/components/ui/badge'

export type StatusTone = 'success' | 'warning' | 'danger' | 'neutral' | 'info'

const icons = {
  success: CircleCheck,
  warning: CircleAlert,
  danger: CircleX,
  neutral: CircleMinus,
  info: Info,
}

/** A status shown with color, an icon and words, so it reads the same without color. */
export function StatusBadge({ tone, children }: { tone: StatusTone; children: ReactNode }) {
  const Icon = icons[tone]
  return (
    <Badge variant={tone}>
      <Icon aria-hidden="true" />
      {children}
    </Badge>
  )
}
