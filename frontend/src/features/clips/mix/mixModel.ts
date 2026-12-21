/** The rules of a mix, the same ones the server enforces (MixService), so a problem is shown before sending. */
export const MIN_INPUTS = 2
export const MAX_INPUTS = 10
export const MAX_GAIN = 2
export const MAX_RESULT_MS = 20 * 60 * 1000
/** More audio than this is not decoded for the preview (memory); the mix can still be made on the server. */
export const MAX_PREVIEW_MS = 15 * 60 * 1000
export const NUDGE_MS = 100

export type Row = {
  /** Its own key: the same clip or sound may be in several rows. */
  key: number
  kind: 'clip' | 'sound'
  /** The clip id or the sound id. */
  refId: string
  name: string
  durationMs: number
  /** 1 is the clip's own level; 0 to 2 (0% to 200%). */
  gain: number
  /** Where it begins inside the result. */
  startMs: number
  muted: boolean
  solo: boolean
}

export type Problem = 'TOO_FEW' | 'TOO_MANY' | 'NO_CLIP' | 'TOO_LONG' | 'NO_CLIP_ROOM'

/** A muted row is silent; when any row is solo, every row that is not solo is silent too. */
export function audible(rows: Row[]): Row[] {
  const anySolo = rows.some((r) => r.solo)
  return rows.filter((r) => !r.muted && (!anySolo || r.solo))
}

/** The result lasts until the latest end of any row. */
export function resultLengthMs(rows: Row[]): number {
  return rows.reduce((end, r) => Math.max(end, r.startMs + r.durationMs), 0)
}

/** What would be sent: only what is heard. */
export function problems(rows: Row[], freeClipSlots: number): Problem[] {
  const heard = audible(rows)
  const found: Problem[] = []
  if (heard.length < MIN_INPUTS) found.push('TOO_FEW')
  if (heard.length > MAX_INPUTS) found.push('TOO_MANY')
  if (heard.length > 0 && !heard.some((r) => r.kind === 'clip')) found.push('NO_CLIP')
  if (resultLengthMs(heard) > MAX_RESULT_MS) found.push('TOO_LONG')
  if (freeClipSlots < 1) found.push('NO_CLIP_ROOM')
  return found
}

export type MixRequest = {
  inputs: { clipId?: string; soundId?: string; gain: number; startMs: number }[]
  title: string
}

export function toRequest(rows: Row[], title: string): MixRequest {
  return {
    inputs: audible(rows).map((r) => ({
      ...(r.kind === 'clip' ? { clipId: r.refId } : { soundId: r.refId }),
      gain: Math.round(r.gain * 100) / 100,
      startMs: Math.round(r.startMs),
    })),
    title,
  }
}

/** Moves a start by {@code deltaMs}; never before 0 and never past the 20 minute limit. */
export function shifted(startMs: number, deltaMs: number): number {
  return Math.min(MAX_RESULT_MS, Math.max(0, Math.round(startMs + deltaMs)))
}

/** A start typed in seconds ("12.4") as milliseconds; text that is not a number gives null. */
export function parseSeconds(text: string): number | null {
  const value = Number(text.trim().replace(',', '.'))
  if (text.trim() === '' || !Number.isFinite(value) || value < 0) return null
  return Math.min(MAX_RESULT_MS, Math.round(value * 1000))
}

export const secondsText = (ms: number) => (ms / 1000).toFixed(1)

/**
 * The loudest sample of each of {@code buckets} equal parts, 0 to 1: enough to draw the shape of the sound.
 */
export function peaksOf(samples: Float32Array, buckets: number): number[] {
  const out: number[] = []
  if (samples.length === 0 || buckets < 1) return out
  const size = Math.max(1, Math.floor(samples.length / buckets))
  for (let b = 0; b < buckets; b++) {
    let peak = 0
    const from = b * size
    const to = Math.min(samples.length, from + size)
    for (let i = from; i < to; i++) peak = Math.max(peak, Math.abs(samples[i]!))
    out.push(Math.min(1, peak))
  }
  return out
}

/** Dragging moves in whole tenths of a second, so the number in the row stays tidy (14.9, not 14.8734). */
export const SNAP_MS = 100
export const snapped = (ms: number) => Math.round(ms / SNAP_MS) * SNAP_MS

const clamp = (value: number, low: number, high: number) => Math.min(high, Math.max(low, value))

/** The moment on the timeline under a pointer, for a lane that starts at {@code left} and is {@code width} wide. */
export function msAtPointer(clientX: number, left: number, width: number, timelineMs: number): number {
  if (width <= 0) return 0
  return clamp(snapped(((clientX - left) / width) * timelineMs), 0, timelineMs)
}

/**
 * Where a block that began at {@code startMs} starts after the pointer moved {@code dxPx} sideways. It stays inside
 * the timeline as it was when the drag began (the timeline grows only when the number is typed), so the block
 * under the pointer never jumps while it is held.
 */
export function draggedStart(
  startMs: number,
  dxPx: number,
  widthPx: number,
  timelineMs: number,
  durationMs: number,
): number {
  if (widthPx <= 0 || dxPx === 0) return startMs
  return clamp(snapped(startMs + (dxPx / widthPx) * timelineMs), 0, Math.max(0, timelineMs - durationMs))
}
