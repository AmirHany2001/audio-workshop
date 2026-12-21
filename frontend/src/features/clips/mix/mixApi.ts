import { useQuery } from '@tanstack/react-query'
import { apiFetch } from '../../../shared/api/client'
import type { Clip } from '../clipsApi'
import type { MixRequest } from './mixModel'

export type Sound = { id: string; slug: string; name: string; category: string; durationMs: number }

export const mixApi = {
  sounds: () => apiFetch<Sound[]>('/sounds'),
  soundAudio: (id: string) => apiFetch<Blob>(`/sounds/${id}/audio`, { parse: 'blob' }),
  mix: (request: MixRequest) => apiFetch<Clip>('/clips/mix', { method: 'POST', body: request }),
}

/** The ready-made sounds. They change only with a new release, so they are kept for the whole visit. */
export function useSounds(language: string) {
  return useQuery({
    queryKey: ['sounds', language],
    queryFn: mixApi.sounds,
    staleTime: Infinity,
  })
}
