/** The rules of a merge, the same ones the server enforces (MergeService), so a problem is shown before sending. */
export const MIN_ROWS = 2
export const MAX_ROWS = 10
export const MAX_CROSSFADE_MS = 5000
export const DEFAULT_CROSSFADE_MS = 2000
export const MAX_RESULT_MS = 20 * 60 * 1000

/** One place in the merge. The same clip may be in several places, so a row has its own key. */
export type Row = { key: number; clipId: string }

export type Problem = 'TOO_FEW' | 'TOO_MANY' | 'CLIP_TOO_SHORT' | 'TOO_LONG' | 'NO_CLIP_ROOM'

/** The clips added up, less one crossfade for every join. */
export function resultLengthMs(lengthsMs: number[], crossfadeMs: number): number {
  const total = lengthsMs.reduce((sum, ms) => sum + ms, 0)
  return total - Math.max(0, lengthsMs.length - 1) * crossfadeMs
}

export function problems(lengthsMs: number[], crossfadeMs: number, freeClipSlots: number): Problem[] {
  const found: Problem[] = []
  if (lengthsMs.length < MIN_ROWS) found.push('TOO_FEW')
  if (lengthsMs.length > MAX_ROWS) found.push('TOO_MANY')
  if (crossfadeMs > 0 && lengthsMs.some((ms) => ms < 2 * crossfadeMs)) found.push('CLIP_TOO_SHORT')
  if (resultLengthMs(lengthsMs, crossfadeMs) > MAX_RESULT_MS) found.push('TOO_LONG')
  if (freeClipSlots < 1) found.push('NO_CLIP_ROOM')
  return found
}

/** Moves a row one place up (-1) or down (+1); at the ends nothing changes. */
export function move(rows: Row[], index: number, delta: -1 | 1): Row[] {
  const to = index + delta
  if (to < 0 || to >= rows.length) return rows
  const next = [...rows]
  ;[next[index], next[to]] = [next[to]!, next[index]!]
  return next
}

/** A copy of the row right after it, if there is still room. */
export function duplicate(rows: Row[], index: number, newKey: number): Row[] {
  if (rows.length >= MAX_ROWS) return rows
  const next = [...rows]
  next.splice(index + 1, 0, { key: newKey, clipId: rows[index]!.clipId })
  return next
}

export function remove(rows: Row[], index: number): Row[] {
  return rows.filter((_, i) => i !== index)
}
