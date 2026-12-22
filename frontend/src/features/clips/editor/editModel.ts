/**
 * What the person chose on the edit screen, and the rules for it. Pure: no React, no network.
 * The rules copy the server's `OperationValidator`; the server stays the real judge, this only stops a request that
 * would be refused anyway.
 */
export const MIN_RESULT_MS = 1000
export const SPEED = { min: 0.5, max: 2, step: 0.05 } as const
export const VOLUME = { min: -40, max: 20, step: 1 } as const
export const PITCH = { min: -12, max: 12, step: 1 } as const
export const LOOP = { min: 2, max: 10, step: 1 } as const
export const ECHO_DELAY = { min: 50, max: 1000, step: 10 } as const
export const ECHO_DECAY = { min: 0.1, max: 0.9, step: 0.05 } as const
export const EQ_DB = { min: -12, max: 12, step: 1 } as const
/** The ten centre frequencies of the server's equaliser. */
export const EQ_BANDS_HZ = [31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000] as const
/** Reverse and loop keep the sound in the server's memory, so the result may be at most this long. */
export const MAX_EFFECT_MS = 10 * 60 * 1000

/** The three simple sliders of the equaliser, each moving a few of the ten bands together. */
export const EQ_GROUPS = { low: [0, 1, 2, 3], mid: [4, 5, 6], high: [7, 8, 9] } as const
export type EqGroup = keyof typeof EQ_GROUPS

export const ECHO_PRESETS = {
  light: { delayMs: 150, decay: 0.25 },
  room: { delayMs: 250, decay: 0.4 },
  hall: { delayMs: 600, decay: 0.6 },
} as const
export type EchoPreset = keyof typeof ECHO_PRESETS

export type Strength = 'LIGHT' | 'MEDIUM' | 'STRONG'
export const STRENGTHS: Strength[] = ['LIGHT', 'MEDIUM', 'STRONG']

/** What a simple slider shows: the average of its bands (they can differ after using the ten sliders). */
export function groupGain(gains: number[], group: EqGroup): number {
  const bands: readonly number[] = EQ_GROUPS[group]
  return Math.round(bands.reduce((sum, i) => sum + gains[i]!, 0) / bands.length)
}

export function withGroupGain(gains: number[], group: EqGroup, db: number): number[] {
  const bands: readonly number[] = EQ_GROUPS[group]
  return gains.map((g, i) => (bands.includes(i) ? db : g))
}

export type Draft = {
  trim: { enabled: boolean; startMs: number; endMs: number }
  speed: { enabled: boolean; factor: number }
  pitch: { enabled: boolean; semitones: number }
  reverse: { enabled: boolean }
  loop: { enabled: boolean; times: number }
  eq: { enabled: boolean; gains: number[] }
  echo: { enabled: boolean; delayMs: number; decay: number }
  gate: { enabled: boolean; level: Strength }
  compressor: { enabled: boolean; level: Strength }
  chorus: { enabled: boolean; level: Strength }
  denoise: { enabled: boolean; level: Strength }
  fade: { enabled: boolean; inMs: number; outMs: number }
  volume: { enabled: boolean; db: number }
  normalize: { enabled: boolean }
}

export type Operation =
  | { type: 'TRIM'; startMs: number; endMs: number }
  | { type: 'SPEED'; factor: number }
  | { type: 'PITCH'; semitones: number }
  | { type: 'REVERSE' }
  | { type: 'LOOP'; times: number }
  | { type: 'EQ'; gainsDb: number[] }
  | { type: 'ECHO'; delayMs: number; decay: number }
  | { type: 'NOISE_GATE'; level: Strength }
  | { type: 'COMPRESSOR'; level: Strength }
  | { type: 'CHORUS'; level: Strength }
  | { type: 'DENOISE'; level: Strength }
  | { type: 'FADE'; inMs: number; outMs: number }
  | { type: 'VOLUME'; db: number }
  | { type: 'NORMALIZE' }

export type ToolId =
  | 'trim'
  | 'denoise'
  | 'speed'
  | 'pitch'
  | 'reverse'
  | 'loop'
  | 'gate'
  | 'eq'
  | 'compressor'
  | 'chorus'
  | 'echo'
  | 'fade'
  | 'volume'
  | 'normalize'

/** The order the server applies the tools in, whatever order the person chose them in. */
export const TOOL_ORDER: ToolId[] = [
  'trim',
  'denoise',
  'speed',
  'pitch',
  'reverse',
  'loop',
  'gate',
  'eq',
  'compressor',
  'chorus',
  'echo',
  'fade',
  'volume',
  'normalize',
]

/** The tools that are on, in the order they will be applied: the chain of chips. */
export function chain(draft: Draft): ToolId[] {
  return TOOL_ORDER.filter((id) => draft[id].enabled)
}

export function withTool(draft: Draft, id: ToolId, enabled: boolean): Draft {
  return { ...draft, [id]: { ...draft[id], enabled } }
}

/** The categories the tools are grouped in on screen. A category with no tools is not shown. */
export const CATEGORIES: { id: 'cutLevel' | 'tone' | 'effects' | 'sounds'; tools: ToolId[] }[] = [
  { id: 'cutLevel', tools: ['trim', 'fade', 'volume', 'denoise', 'gate', 'compressor', 'normalize'] },
  { id: 'tone', tools: ['speed', 'pitch', 'eq'] },
  { id: 'effects', tools: ['chorus', 'echo', 'reverse', 'loop'] },
  { id: 'sounds', tools: [] },
]

export type Problem = 'nothing' | 'range' | 'tooShort' | 'fade' | 'pitchZero' | 'eqFlat' | 'tooLong'

export function initialDraft(durationMs: number): Draft {
  return {
    trim: { enabled: false, startMs: 0, endMs: durationMs },
    speed: { enabled: false, factor: 1 },
    pitch: { enabled: false, semitones: 2 },
    reverse: { enabled: false },
    loop: { enabled: false, times: 2 },
    eq: { enabled: false, gains: EQ_BANDS_HZ.map(() => 0) },
    echo: { enabled: false, ...ECHO_PRESETS.room },
    gate: { enabled: false, level: 'MEDIUM' },
    compressor: { enabled: false, level: 'MEDIUM' },
    chorus: { enabled: false, level: 'MEDIUM' },
    denoise: { enabled: false, level: 'STRONG' },
    fade: { enabled: false, inMs: 1000, outMs: 1000 },
    volume: { enabled: false, db: 0 },
    normalize: { enabled: false },
  }
}

/** Only the tools that are switched on. The order does not matter: the server applies them in TOOL_ORDER. */
export function buildOps(draft: Draft): Operation[] {
  const ops: Operation[] = []
  if (draft.trim.enabled) ops.push({ type: 'TRIM', startMs: draft.trim.startMs, endMs: draft.trim.endMs })
  if (draft.speed.enabled) ops.push({ type: 'SPEED', factor: draft.speed.factor })
  if (draft.pitch.enabled) ops.push({ type: 'PITCH', semitones: draft.pitch.semitones })
  if (draft.reverse.enabled) ops.push({ type: 'REVERSE' })
  if (draft.loop.enabled) ops.push({ type: 'LOOP', times: draft.loop.times })
  if (draft.eq.enabled) ops.push({ type: 'EQ', gainsDb: draft.eq.gains })
  if (draft.echo.enabled) ops.push({ type: 'ECHO', delayMs: draft.echo.delayMs, decay: draft.echo.decay })
  if (draft.denoise.enabled) ops.push({ type: 'DENOISE', level: draft.denoise.level })
  if (draft.gate.enabled) ops.push({ type: 'NOISE_GATE', level: draft.gate.level })
  if (draft.compressor.enabled) ops.push({ type: 'COMPRESSOR', level: draft.compressor.level })
  if (draft.chorus.enabled) ops.push({ type: 'CHORUS', level: draft.chorus.level })
  if (draft.fade.enabled) ops.push({ type: 'FADE', inMs: draft.fade.inMs, outMs: draft.fade.outMs })
  if (draft.volume.enabled) ops.push({ type: 'VOLUME', db: draft.volume.db })
  if (draft.normalize.enabled) ops.push({ type: 'NORMALIZE' })
  return ops
}

/** How long the result will be: the kept part, divided by the speed, times the loop, plus the echo's tail. */
export function resultDurationMs(draft: Draft, durationMs: number): number {
  let length = draft.trim.enabled ? draft.trim.endMs - draft.trim.startMs : durationMs
  if (draft.speed.enabled) length = Math.round(length / draft.speed.factor)
  if (draft.loop.enabled) length *= draft.loop.times
  if (draft.echo.enabled) length += draft.echo.delayMs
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
  if (draft.pitch.enabled && draft.pitch.semitones === 0) found.push('pitchZero')
  if (draft.eq.enabled && draft.eq.gains.every((g) => g === 0)) found.push('eqFlat')
  if ((draft.reverse.enabled || draft.loop.enabled) && length > MAX_EFFECT_MS) found.push('tooLong')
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
