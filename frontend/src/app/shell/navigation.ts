import { House, type LucideIcon } from 'lucide-react'

export type NavigationItem = { to: string; label: string; icon: LucideIcon }

// Add an entry only when its route exists.
export const navigationItems: NavigationItem[] = [{ to: '/', label: 'Home', icon: House }]
