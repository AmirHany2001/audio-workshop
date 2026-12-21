import { apiFetch } from '../../shared/api/client'
import { uploadFile } from '../../shared/api/upload'

export type ClipState =
  'PENDING_UPLOAD' | 'UPLOADED' | 'QUEUED' | 'PROCESSING' | 'DONE' | 'FAILED' | 'EXPIRED' | 'DELETED'

export type Clip = {
  id: string
  title: string
  state: ClipState
  errorCode: string | null
  sourceDurationMs: number | null
  sourceSizeBytes: number | null
  outputDurationMs: number | null
  outputSizeBytes: number | null
  createdAt: string
  doneAt: string | null
  expiresAt: string | null
}

export type Quota = { clipsUsed: number; clipsMax: number; bytesUsed: number; bytesMax: number }
export type ClipList = { clips: Clip[]; quota: Quota }

/**
 * Work the server is doing right now: the list is asked again while any clip is in one of these.
 * UPLOADED is not one of them: the file is stored and waits for the person to choose an edit, so nothing changes by itself.
 */
const ACTIVE: ClipState[] = ['PENDING_UPLOAD', 'QUEUED', 'PROCESSING']
export const isActive = (clip: Clip) => ACTIVE.includes(clip.state)

export const clipsApi = {
  list: () => apiFetch<ClipList>('/clips'),
  rename: (id: string, title: string) => apiFetch<Clip>(`/clips/${id}`, { method: 'PATCH', body: { title } }),
  merge: (input: { clipIds: string[]; crossfadeMs: number; title: string }) =>
    apiFetch<Clip>('/clips/merge', { method: 'POST', body: input }),
  remove: (id: string) => apiFetch(`/clips/${id}`, { method: 'DELETE' }),
  download: (id: string) => apiFetch<Blob>(`/clips/${id}/download`, { parse: 'blob' }),
  upload: (file: File, options: { onProgress?: (fraction: number) => void; signal?: AbortSignal }) =>
    uploadFile<Clip>('/clips/uploads', file, options),
}
