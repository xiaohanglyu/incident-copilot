import { Menu, Siren } from 'lucide-react'
import { useState } from 'react'
import { NavLink, Outlet } from 'react-router'
import { Button } from '@/components/ui/button'
import { Sheet, SheetContent, SheetDescription, SheetTitle, SheetTrigger } from '@/components/ui/sheet'
import { cn } from '@/lib/utils'
import { navigationItems } from './navigation'
import { usePageTitle } from './page-title'

/** Sidebar beside the workspace on desktop; a drawer opened from the header on phones. */
export function AppShell() {
  const title = usePageTitle()
  const [isDrawerOpen, setDrawerOpen] = useState(false)

  return (
    <div className="min-h-dvh lg:flex">
      <aside className="sticky top-0 hidden h-dvh w-64 shrink-0 flex-col bg-slate-950 text-slate-100 lg:flex">
        <Brand />
        <Navigation label="Main" />
      </aside>

      <div className="flex min-w-0 flex-1 flex-col">
        <header className="sticky top-0 z-40 flex items-center gap-3 border-b bg-white px-4 py-3 lg:px-8">
          <Sheet open={isDrawerOpen} onOpenChange={setDrawerOpen}>
            <SheetTrigger asChild>
              <Button variant="ghost" size="icon" className="lg:hidden" aria-label="Open navigation">
                <Menu aria-hidden="true" className="size-5" />
              </Button>
            </SheetTrigger>
            <SheetContent closeLabel="Close navigation" className="bg-slate-950 text-slate-100">
              <SheetTitle className="sr-only">Navigation</SheetTitle>
              <SheetDescription className="sr-only">Choose a page.</SheetDescription>
              <Brand />
              <Navigation label="Main" onNavigate={() => setDrawerOpen(false)} />
            </SheetContent>
          </Sheet>
          <h1 className="min-w-0 text-lg font-semibold [overflow-wrap:anywhere]">{title}</h1>
        </header>

        <main className="min-w-0 flex-1 p-4 lg:p-8">
          <Outlet />
        </main>
      </div>
    </div>
  )
}

function Brand() {
  return (
    <div className="flex items-center gap-2 px-5 py-5 pr-14 font-semibold">
      <Siren aria-hidden="true" className="size-5 text-indigo-400" />
      Incident Copilot
    </div>
  )
}

function Navigation({ label, onNavigate }: { label: string; onNavigate?: () => void }) {
  return (
    <nav aria-label={label} className="flex flex-col gap-1 px-3">
      {navigationItems.map(({ to, label: itemLabel, icon: Icon }) => (
        <NavLink
          key={to}
          to={to}
          end
          onClick={onNavigate}
          className={({ isActive }) =>
            cn(
              'flex min-h-10 items-center gap-3 rounded-md px-3 text-sm font-medium outline-none focus-visible:ring-2 focus-visible:ring-indigo-400',
              isActive ? 'bg-indigo-600 text-white' : 'text-slate-300 hover:bg-white/10 hover:text-white',
            )
          }
        >
          <Icon aria-hidden="true" className="size-4" />
          {itemLabel}
        </NavLink>
      ))}
    </nav>
  )
}
