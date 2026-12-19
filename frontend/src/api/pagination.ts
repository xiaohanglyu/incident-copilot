export const DEFAULT_PAGE_SIZE = 10
export const MAX_PAGE_SIZE = 100

export type PageRequest = { page: number; size: number }

/** Zero-based page, size between 1 and 100, like the backend accepts. */
export function normalizePageRequest(page?: number, size?: number): PageRequest {
  const safePage = Number.isInteger(page) && page! > 0 ? page! : 0
  if (!Number.isInteger(size) || size! < 1) return { page: safePage, size: DEFAULT_PAGE_SIZE }
  return { page: safePage, size: Math.min(size!, MAX_PAGE_SIZE) }
}

export function pageSearchParams({ page, size }: PageRequest, filters: Record<string, string | undefined> = {}) {
  const params = new URLSearchParams({ page: String(page), size: String(size) })
  for (const [name, value] of Object.entries(filters)) {
    if (value !== undefined && value !== '') params.set(name, value)
  }
  return params.toString()
}
