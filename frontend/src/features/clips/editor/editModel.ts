/**
 * What the person chose on the edit screen, and the rules for it. Pure: no React, no network.
 * The rules copy the server's `OperationValidator`; the server stays the real judge, this only stops a request that
 * would be refused anyway.
 */
export const MIN_RESULT_MS = 1000
export const SPEED = { min: 0.5, max: 2, step: 0.05 } as const
export const VOLUME = { min: -40, max: 20, step: 1 } as const

export type Draft = {
  trim: { enabled: boolean; startMs: number; endMs: number }
  speed: { enabled: boolean; factor: number }
  fade: { enabled: boolean; inMs: number; outMs: number }
  volume: { enabled: boolean; db: number }
  normalize: { enabled: boolean }
}

export type Operation =
  | { type: 'TRIM'; startMs: number; endMs: number }
  | { type: 'SPEED'; factor: number }
  | { type: 'FADE'; inMs: number; outMs: number }
  | { type: 'VOLUME'; db: number }
  | { type: 'NORMALIZE' }

export type ToolId = 'trim' | 'speed' | 'fade' | 'volume' | 'normalize'

/** The order the server applies the tools in, whatever order the person chose them in. */
export const TOOL_ORDER: ToolId[] = ['trim', 'speed', 'fade', 'volume', 'normalize']

/** The tools that are on, in the order they will be applied: the chain of chips. */
export function chain(draft: Draft): ToolId[] {
  return TOOL_ORDER.filter((id) => draft[id].enabled)
}

export function withTool(draft: Draft, id: ToolId, enabled: boolean): Draft {
  return { ...draft, [id]: { ...draft[id], enabled } }
}

/** The categories the tools are grouped in on screen. A category with no tools is not shown. */
export const CATEGORIES: { id: 'cutLevel' | 'tone' | 'sounds'; tools: ToolId[] }[] = [
  { id: 'cutLevel', tools: ['trim', 'fade', 'volume', 'normalize'] },
  { id: 'tone', tools: ['speed'] },
  { id: 'sounds', tools: [] },
]

export type Problem = 'nothing' | 'range' | 'tooShort' | 'fade'

export function initialDraft(durationMs: number): Draft {
  return {
    trim: { enabled: false, startMs: 0, endMs: durationMs },
    speed: { enabled: false, factor: 1 },
    fade: { enabled: false, inMs: 1000, outMs: 1000 },
    volume: { enabled: false, db: 0 },
    normalize: { enabled: false },
  }
}

/** Only the tools that are switched on. The order does not matter: the server always applies trim, speed, fade, volume, normalize. */
export function buildOps(draft: Draft): Operation[] {
  const ops: Operation[] = []
  if (draft.trim.enabled) ops.push({ type: 'TRIM', startMs: draft.trim.startMs, endMs: draft.trim.endMs })
  if (draft.speed.enabled) ops.push({ type: 'SPEED', factor: draft.speed.factor })
  if (draft.fade.enabled) ops.push({ type: 'FADE', inMs: draft.fade.inMs, outMs: draft.fade.outMs })
  if (draft.volume.enabled) ops.push({ type: 'VOLUME', db: draft.volume.db })
  if (draft.normalize.enabled) ops.push({ type: 'NORMALIZE' })
  return ops
}

/** How long the result will be: the kept part, divided by the speed. */
export function resultDurationMs(draft: Draft, durationMs: number): number {
  let length = draft.trim.enabled ? draft.trim.endMs - draft.trim.startMs : durationMs
  if (draft.speed.enabled) length = Math.round(length / draft.speed.factor)
  return length
}

/** The reasons the request would be refused. An empty list means it can be sent. */
export function problems(draft: Draft, durationMs: number): Problem[] {
  const found: Problem[] = []
  if (buildOps(draft).length === 0) found.push('nothing')
  const { startMs, endMs } = draft.trim
  if (draft.trim.enabled && (startMs < 0 || startMs >= endMs || endMs > durationMs)) found.push('range')
  const length = resultDurationMs(draft, durationMs)
  if (length < MIN_RESULT_MS && !found.includes('range')) found.push('tooShort')
  if (draft.fade.enabled) {
    const { inMs, outMs } = draft.fade
    if (inMs < 0 || outMs < 0 || (inMs === 0 && outMs === 0) || inMs + outMs > length) found.push('fade')
  }
  return found
}

/** Volume in decibels as a player gain between 0 and 1 (a browser player cannot go above 1, so a boost is not previewed). */
export function previewGain(db: number): number {
  return Math.min(1, Math.pow(10, db / 20))
}
