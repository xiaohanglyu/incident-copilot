import { useEffect } from 'react'
import { useMatches } from 'react-router'

export type RouteHandle = { title: string }

/** The title of the deepest route that names one. It also becomes the tab title. */
export function usePageTitle(): string {
  const matches = useMatches()
  const handle = [...matches].reverse().find((match) => (match.handle as RouteHandle | undefined)?.title)
  const title = (handle?.handle as RouteHandle | undefined)?.title ?? 'Incident Copilot'
  useEffect(() => {
    document.title = title === 'Incident Copilot' ? title : `${title} · Incident Copilot`
  }, [title])
  return title
}
