import { apiFetch } from '../../../shared/api/client'

export type Mode = 'TWO' | 'FOUR'
export type StemName = 'vocals' | 'music' | 'drums' | 'bass' | 'other'
export type Stem = { name: StemName; sizeBytes: number; durationMs: number; saved: boolean }
export type Separation = {
  id: string
  mode: Mode
  state: 'QUEUED' | 'RUNNING' | 'DONE' | 'FAILED'
  errorCode: string | null
  expiresAt: string | null
  stems: Stem[]
}
export type Overview = {
  available: boolean
  remainingToday: number
  maxDurationMs: number
  items: Separation[]
}

export const isRunning = (item: Separation) => item.state === 'QUEUED' || item.state === 'RUNNING'

export const separationKey = (clipId: string) => ['separations', clipId] as const

export const separationApi = {
  overview: (clipId: string) => apiFetch<Overview>(`/clips/${clipId}/separations`),
  start: (clipId: string, mode: Mode) =>
    apiFetch<Separation>(`/clips/${clipId}/separations`, { method: 'POST', body: { mode } }),
  audio: (id: string, stem: StemName) =>
    apiFetch<Blob>(`/separations/${id}/stems/${stem}`, { parse: 'blob' }),
  save: (id: string, stem: StemName, title: string) =>
    apiFetch<{ clipId: string }>(`/separations/${id}/stems/${stem}/save`, {
      method: 'POST',
      body: { title },
    }),
}
