export const PROJECT_ROLES = ['PROJECT_OWNER', 'ON_CALL_ENGINEER', 'STAKEHOLDER'] as const
export type ProjectRole = (typeof PROJECT_ROLES)[number]

export const GLOBAL_ROLES = ['ADMIN'] as const
export type GlobalRole = (typeof GLOBAL_ROLES)[number]

export type Role = ProjectRole | GlobalRole

const labels: Record<Role, string> = {
  ADMIN: 'Admin',
  PROJECT_OWNER: 'Owner',
  ON_CALL_ENGINEER: 'On-call engineer',
  STAKEHOLDER: 'Stakeholder',
}

const descriptions: Record<ProjectRole, string> = {
  PROJECT_OWNER: 'Manages the project and its members',
  ON_CALL_ENGINEER: 'Opens incidents and investigates them',
  STAKEHOLDER: 'Follows incidents shared with them',
}

export function roleLabel(role: string): string {
  return labels[role as Role] ?? role
}

export function roleDescription(role: ProjectRole): string {
  return descriptions[role]
}

export function isProjectRole(value: string): value is ProjectRole {
  return (PROJECT_ROLES as readonly string[]).includes(value)
}

/** Roles in a stable order for display. */
export function sortRoles<T extends string>(roles: readonly T[]): T[] {
  const order: string[] = [...GLOBAL_ROLES, ...PROJECT_ROLES]
  return [...roles].sort((left, right) => order.indexOf(left) - order.indexOf(right))
}
