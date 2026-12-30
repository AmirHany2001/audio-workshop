import { apiFetch } from '../../shared/api/client'

/** The five choices and their values; AUTO leaves one to the composer. The order is the order on screen. */
export const CHOICES = {
  mood: ['AUTO', 'JOYFUL', 'CALM', 'SAD'],
  speed: ['AUTO', 'SLOW', 'MEDIUM', 'FAST'],
  style: ['AUTO', 'EASTERN', 'WESTERN', 'CHURCH'],
  instrument: ['AUTO', 'NAY', 'OUD', 'PIANO', 'ORGAN'],
  maqam: ['AUTO', 'RAST', 'BAYATI', 'SABA', 'SIKAH', 'HIJAZ', 'NAHAWAND', 'KURD', 'AJAM'],
} as const

export type ChoiceName = keyof typeof CHOICES
export type Choices = { [K in ChoiceName]: (typeof CHOICES)[K][number] }
export type Melody = {
  id: string
  state: 'QUEUED' | 'RUNNING' | 'DONE' | 'FAILED'
  errorCode: string | null
  choices: Choices
  clipId: string | null
  createdAt: string
}
export type Overview = {
  available: boolean
  remainingToday: number
  maxChars: number
  items: Melody[]
}

export const isRunning = (item: Melody) => item.state === 'QUEUED' || item.state === 'RUNNING'

export const melodyKey = ['melodies'] as const

export const melodyApi = {
  overview: () => apiFetch<Overview>('/melodies'),
  start: (lyrics: string, choices: Choices) =>
    apiFetch<Melody>('/melodies', { method: 'POST', body: { lyrics, ...choices } }),
}
