import { useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'

/**
 * State that is still there when the person leaves the page and comes back. It lives only in memory, in the query
 * cache, so a reload forgets it and signing out clears it.
 */
export function useDraft<T>(name: string, initial: T) {
  const queryClient = useQueryClient()
  const key = ['draft', name]
  const [value, setValue] = useState<T>(() => queryClient.getQueryData<T>(key) ?? initial)
  const set = (next: T) => {
    queryClient.setQueryDefaults(['draft'], { gcTime: Infinity })
    queryClient.setQueryData(key, next)
    setValue(next)
  }
  return [value, set] as const
}
