import { useQuery } from '@tanstack/react-query'
import { clipsApi, isActive } from './clipsApi'

export const CLIPS_KEY = ['clips'] as const

/** How long to wait before asking again: quick at first, then slower the longer a clip stays busy. */
export function pollDelay(refreshes: number): number {
  if (refreshes < 10) return 2000
  if (refreshes < 20) return 4000
  return 8000
}

/**
 * The clip list. While any clip is still being worked on it is asked again; with nothing active it stops.
 * TanStack Query also pauses the timer while the tab is hidden.
 */
export function useClips() {
  return useQuery({
    queryKey: CLIPS_KEY,
    queryFn: clipsApi.list,
    refetchInterval: (query) => {
      const clips = query.state.data?.clips
      return clips?.some(isActive) ? pollDelay(query.state.dataUpdateCount) : false
    },
  })
}
