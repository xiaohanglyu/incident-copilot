import { Menu, Siren } from 'lucide-react'
import { useState } from 'react'
import { NavLink, Outlet, useMatch } from 'react-router'
import { Button } from '@/components/ui/button'
import { Sheet, SheetContent, SheetDescription, SheetTitle, SheetTrigger } from '@/components/ui/sheet'
import { useAccess } from '@/features/access/use-access'
import { ProjectSwitcher } from '@/features/projects/project-switcher'
import { useIsProjectActive } from '@/features/projects/use-projects'
import { AccountPanel } from '@/features/session/account-panel'
import { useSessionState } from '@/features/session/session-context'
import { SessionGate } from '@/features/session/session-gate'
import { cn } from '@/lib/utils'
import { navigationSections, type NavigationSection } from './navigation'
import { useIsPublicRoute, usePageTitle } from './page-title'

/** Sidebar beside the workspace on desktop; a drawer opened from the header on phones. */
export function AppShell() {
  const title = usePageTitle()
  const isPublic = useIsPublicRoute()
  const [isDrawerOpen, setDrawerOpen] = useState(false)
  const closeDrawer = () => setDrawerOpen(false)

  return (
    <div className="min-h-dvh lg:flex">
      <aside className="sticky top-0 hidden h-dvh w-64 shrink-0 flex-col overflow-y-auto bg-slate-950 text-slate-100 lg:flex">
        <SidebarContent />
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
              <SidebarContent onNavigate={closeDrawer} />
            </SheetContent>
          </Sheet>
          <h1 className="min-w-0 text-lg font-semibold [overflow-wrap:anywhere]">{title}</h1>
        </header>

        <main className="min-w-0 flex-1 p-4 lg:p-8">
          {isPublic ? (
            <Outlet />
          ) : (
            <SessionGate>
              <Outlet />
            </SessionGate>
          )}
        </main>
      </div>
    </div>
  )
}

function SidebarContent({ onNavigate }: { onNavigate?: () => void }) {
  const isAuthenticated = useSessionState().status === 'authenticated'
  return (
    <div className="flex min-h-full flex-1 flex-col">
      <Brand />
      {isAuthenticated ? <SignedInNavigation onNavigate={onNavigate} /> : <Navigation sections={navigationSections(null, null)} onNavigate={onNavigate} />}
      <div className="mt-auto">
        <AccountPanel />
      </div>
    </div>
  )
}

function SignedInNavigation({ onNavigate }: { onNavigate?: () => void }) {
  const access = useAccess()
  const projectId = useMatch('/projects/:projectId/*')?.params.projectId ?? null
  const isProjectActive = useIsProjectActive(projectId, projectId !== null && access.can('VIEW_PROJECT', projectId))
  return (
    <>
      <ProjectSwitcher onSwitch={onNavigate} />
      <Navigation sections={navigationSections(access, projectId, isProjectActive)} onNavigate={onNavigate} />
    </>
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

function Navigation({ sections, onNavigate }: { sections: NavigationSection[]; onNavigate?: () => void }) {
  return (
    <div className="flex flex-col gap-4 px-3">
      {sections.map((section) => (
        <nav key={section.label} aria-label={section.label} className="flex flex-col gap-1">
          {section.label !== 'Main' && (
            <p className="px-3 text-xs font-semibold tracking-wide text-slate-400 uppercase">{section.label}</p>
          )}
          {section.items.map(({ to, label, icon: Icon }) => (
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
              {label}
            </NavLink>
          ))}
        </nav>
      ))}
    </div>
  )
}
