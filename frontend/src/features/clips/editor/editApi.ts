import { apiFetch } from '../../../shared/api/client'
import type { Clip } from '../clipsApi'
import type { Operation } from './editModel'

/** Reading a clip's audio for the waveform is skipped above this size: decoding it in the browser is heavy on a phone. */
export const WAVEFORM_MAX_BYTES = 50 * 1024 * 1024

export const editApi = {
  get: (id: string) => apiFetch<Clip>(`/clips/${id}`),
  submit: (id: string, ops: Operation[]) =>
    apiFetch<Clip>(`/clips/${id}/edits`, { method: 'POST', body: { ops } }),
  /** The audio the edit starts from: the uploaded file before the first edit, the last result after. */
  audio: (clip: Clip) =>
    apiFetch<Blob>(`/clips/${clip.id}/${clip.state === 'UPLOADED' ? 'source' : 'download'}`, {
      parse: 'blob',
    }),
}

/** The length the next edit starts from: after an edit that is the result, before it the upload. */
export function currentDurationMs(clip: Clip): number | null {
  return clip.state === 'DONE' ? clip.outputDurationMs : clip.sourceDurationMs
}

export function currentSizeBytes(clip: Clip): number | null {
  return clip.state === 'DONE' ? clip.outputSizeBytes : clip.sourceSizeBytes
}

/** Only these have a file the page can play. A FAILED clip keeps its source on the server but offers no download. */
export function hasAudio(clip: Clip): boolean {
  return clip.state === 'UPLOADED' || clip.state === 'DONE'
}

export function canEdit(clip: Clip): boolean {
  return clip.state === 'UPLOADED' || clip.state === 'DONE' || clip.state === 'FAILED'
}
