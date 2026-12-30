import { apiFetch } from '../../shared/api/client'

export type Voice = 'IAPETUS' | 'ACHIRD'
export type Voiceover = {
  id: string
  state: 'QUEUED' | 'RUNNING' | 'DONE' | 'FAILED'
  errorCode: string | null
  chars: number
  voice: Voice
  clipId: string | null
  createdAt: string
}
export type Overview = {
  available: boolean
  remainingChars: number
  maxChars: number
  previewsLeft: number
  items: Voiceover[]
}

export const isRunning = (item: Voiceover) => item.state === 'QUEUED' || item.state === 'RUNNING'

export const voiceoverKey = ['voiceovers'] as const

export const voiceoverApi = {
  overview: () => apiFetch<Overview>('/voiceovers'),
  start: (text: string, voice: Voice) =>
    apiFetch<Voiceover>('/voiceovers', { method: 'POST', body: { text, voice } }),
  preview: (text: string, voice: Voice) =>
    apiFetch<Blob>('/voiceovers/preview', {
      method: 'POST',
      body: { text, voice },
      parse: 'blob',
    }),
}
