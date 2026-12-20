import { useQuery } from '@tanstack/react-query'
import { isActive } from '../clipsApi'
import { pollDelay } from '../useClips'
import { editApi } from './editApi'

export const clipKey = (id: string) => ['clip', id] as const

/** One clip. While the server is working on it, it is asked again; with nothing active the asking stops. */
export function useClip(id: string) {
  return useQuery({
    queryKey: clipKey(id),
    queryFn: () => editApi.get(id),
    refetchInterval: (query) => {
      const clip = query.state.data
      return clip && isActive(clip) ? pollDelay(query.state.dataUpdateCount) : false
    },
  })
}
