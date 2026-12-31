import {
  BookOpen,
  Cpu,
  FolderKanban,
  House,
  LayoutDashboard,
  MessagesSquare,
  Plug,
  Siren,
  Users,
  UsersRound,
  Wrench,
  type LucideIcon,
} from 'lucide-react'
import type { Access } from '@/features/access/use-access'

export type NavigationItem = { to: string; label: string; icon: LucideIcon }
export type NavigationSection = { label: string; items: NavigationItem[] }

/**
 * What the user can open: Home for everyone, the current project's pages by its grants,
 * and administration by global grants. Nothing protected shows before access is known.
 * Project Chat shows only once the project is known to be active.
 */
export function navigationSections(
  access: Access | null,
  projectId: string | null,
  isProjectActive = false,
): NavigationSection[] {
  const sections: NavigationSection[] = [{ label: 'Main', items: [{ to: '/', label: 'Home', icon: House }] }]
  if (!access || access.status !== 'ready') return sections

  if (projectId && access.can('VIEW_PROJECT', projectId)) {
    const items: NavigationItem[] = [{ to: `/projects/${projectId}`, label: 'Overview', icon: LayoutDashboard }]
    if (access.can('VIEW_INCIDENT', projectId)) {
      items.push({ to: `/projects/${projectId}/incidents`, label: 'Incidents', icon: Siren })
    }
    if (isProjectActive) items.push({ to: `/projects/${projectId}/chat`, label: 'Project Chat', icon: MessagesSquare })

    if (access.can('VIEW_DOCUMENTS', projectId)) {
      items.push({ to: `/projects/${projectId}/knowledge`, label: 'Knowledge', icon: BookOpen })
    }
    if (access.can('VIEW_PROJECT_TOOLS', projectId)) {
      items.push({ to: `/projects/${projectId}/tools`, label: 'Tools', icon: Wrench })
    }

    if (access.can('MANAGE_MCP_CONNECTIONS', projectId)) {
      items.push({ to: `/projects/${projectId}/mcp-servers`, label: 'MCP Servers', icon: Plug })
    }
    if (access.can('MANAGE_PROJECT_MEMBERS', projectId)) {
      items.push({ to: `/projects/${projectId}/members`, label: 'Members', icon: UsersRound })
    }
    sections.push({ label: 'Project', items })
  }

  const admin: NavigationItem[] = []
  if (access.can('MANAGE_USERS_AND_ROLES')) admin.push({ to: '/admin/users', label: 'Users', icon: Users })
  if (access.can('MANAGE_PROJECTS')) admin.push({ to: '/admin/projects', label: 'Projects', icon: FolderKanban })
  if (access.can('MANAGE_MODEL_CONFIGURATION')) admin.push({ to: '/admin/models', label: 'Model Registry', icon: Cpu })
  if (access.can('VIEW_TOOL_REGISTRY')) admin.push({ to: '/admin/tools', label: 'Tools', icon: Wrench })
  if (access.can('MANAGE_TOOL_INTEGRATIONS')) admin.push({ to: '/admin/mcp-templates', label: 'MCP Templates', icon: Plug })
  if (admin.length > 0) sections.push({ label: 'Administration', items: admin })
  return sections
}
