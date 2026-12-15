import { useEffect } from 'react'
import { useMatches } from 'react-router'

export type RouteHandle = {
  title: string
  /** Shown without a session, such as the not-found page. */
  isPublic?: boolean
}

function deepestHandle(matches: ReturnType<typeof useMatches>): RouteHandle | undefined {
  return [...matches].reverse().map((match) => match.handle as RouteHandle | undefined).find((handle) => handle?.title)
}

/** The title of the deepest route that names one. It also becomes the tab title. */
export function usePageTitle(): string {
  const title = deepestHandle(useMatches())?.title ?? 'Incident Copilot'
  useEffect(() => {
    document.title = title === 'Incident Copilot' ? title : `${title} · Incident Copilot`
  }, [title])
  return title
}

export function useIsPublicRoute(): boolean {
  return deepestHandle(useMatches())?.isPublic === true
}
