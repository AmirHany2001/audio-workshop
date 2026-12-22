/**
 * The preview of an edit, worked out in the browser. Pure: samples in, samples out, so it can be tested. It copies the
 * server's filters (FfmpegCommandBuilder) closely, not exactly: the saved clip is always made by the server.
 */
import type { Draft, ToolId } from './editModel'
import { EQ_BANDS_HZ, chain } from './editModel'

export const PREVIEW_MS = 20_000
/** The whole clip has to be decoded to cut a piece out of it, so very long clips have no preview. */
export const MAX_PREVIEW_SOURCE_MS = 15 * 60 * 1000

/** Tools the browser cannot imitate: denoise needs the server's model, pitch needs a time stretcher, normalize needs the server's loudness measure. */
const NOT_HEARD: ToolId[] = ['denoise', 'pitch', 'normalize']
export const blockingTools = (draft: Draft): ToolId[] => chain(draft).filter((id) => NOT_HEARD.includes(id))

export type Window = { fromMs: number; toMs: number }

/**
 * The part of the RESULT to play: 20 seconds starting where the playhead stands. The playhead is on the original clip,
 * so it is first turned into the moment of the result that shows that sound. Near the end it is the last 20 seconds.
 */
export function windowFor(draft: Draft, sourceMs: number, resultMs: number, playheadMs: number): Window {
  const start = draft.trim.enabled ? draft.trim.startMs : 0
  const end = draft.trim.enabled ? draft.trim.endMs : sourceMs
  const factor = draft.speed.enabled ? draft.speed.factor : 1
  const kept = (end - start) / factor
  let at = Math.min(kept, Math.max(0, (playheadMs - start) / factor))
  // Reversed, the same sound is heard at the mirrored moment. An untouched playhead still means "from the start".
  if (draft.reverse.enabled && playheadMs > start) at = kept - at
  const from = Math.min(at, Math.max(0, resultMs - PREVIEW_MS))
  return { fromMs: Math.round(from), toMs: Math.round(Math.min(resultMs, from + PREVIEW_MS)) }
}

/** A peaking filter of one equaliser band (the usual "cookbook" biquad, width 0.7 octave like the server). */
export function peaking(samples: Float32Array, sampleRate: number, hz: number, db: number): Float32Array {
  if (db === 0 || hz >= sampleRate / 2) return samples
  const a = Math.pow(10, db / 40)
  const w = (2 * Math.PI * hz) / sampleRate
  const alpha = Math.sin(w) * Math.sinh(((Math.LN2 / 2) * 0.7 * w) / Math.sin(w))
  const a0 = 1 + alpha / a
  const b0 = (1 + alpha * a) / a0
  const b1 = (-2 * Math.cos(w)) / a0
  const b2 = (1 - alpha * a) / a0
  const a1 = b1
  const a2 = (1 - alpha / a) / a0
  const out = new Float32Array(samples.length)
  let x1 = 0
  let x2 = 0
  let y1 = 0
  let y2 = 0
  for (let i = 0; i < samples.length; i++) {
    const x = samples[i]!
    const y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
    x2 = x1
    x1 = x
    y2 = y1
    y1 = y
    out[i] = y
  }
  return out
}

/* The server's numbers for the three strengths (FfmpegCommandBuilder): change both together. */
const GATE = {
  LIGHT: { threshold: 0.0056, range: 0.1 },
  MEDIUM: { threshold: 0.0126, range: 0.03 },
  STRONG: { threshold: 0.0316, range: 0.01 },
}
const COMPRESSOR = {
  LIGHT: { threshold: 0.125, ratio: 2, makeup: 1.5 },
  MEDIUM: { threshold: 0.089, ratio: 4, makeup: 2 },
  STRONG: { threshold: 0.063, ratio: 8, makeup: 3 },
}
/** in gain, out gain, then per copy: delay ms, level, speed Hz, depth ms; and the make-up in dB. */
const CHORUS = {
  LIGHT: { inGain: 0.7, outGain: 0.9, copies: [[55, 0.4, 0.25, 2]], db: 3 },
  MEDIUM: {
    inGain: 0.6,
    outGain: 0.9,
    copies: [
      [50, 0.4, 0.25, 2],
      [60, 0.32, 0.4, 2.3],
    ],
    db: 3,
  },
  STRONG: {
    inGain: 0.5,
    outGain: 0.9,
    copies: [
      [50, 0.4, 0.25, 2],
      [60, 0.32, 0.4, 2.3],
      [40, 0.3, 0.3, 1.3],
    ],
    db: 5,
  },
}

/** Changes each sample's level by what {@code gain} says for the loudness around it (quick to rise, slow to fall). */
function byLoudness(
  samples: Float32Array,
  sampleRate: number,
  attackMs: number,
  releaseMs: number,
  gain: (level: number) => number,
) {
  const attack = 1 - Math.exp(-1000 / (attackMs * sampleRate))
  const release = 1 - Math.exp(-1000 / (releaseMs * sampleRate))
  let power = 0
  for (let i = 0; i < samples.length; i++) {
    const now = samples[i]! * samples[i]!
    power += (now - power) * (now > power ? attack : release)
    samples[i] = samples[i]! * gain(Math.sqrt(power))
  }
}

/** Late, slowly wavering copies added to the sound. {@code first} is where these samples sit, so the wavering matches. */
function chorused(
  samples: Float32Array,
  sampleRate: number,
  level: keyof typeof CHORUS,
  first: number,
): Float32Array {
  const { inGain, outGain, copies, db } = CHORUS[level]
  const make = outGain * Math.pow(10, db / 20)
  const out = new Float32Array(samples.length)
  for (let i = 0; i < samples.length; i++) {
    const seconds = (first + i) / sampleRate
    let value = samples[i]! * inGain
    for (const [delay, decay, speed, depth] of copies as [number, number, number, number][]) {
      const late = delay + (depth / 2) * (1 + Math.sin(2 * Math.PI * speed * seconds))
      value += (samples[i - Math.round((late * sampleRate) / 1000)] ?? 0) * decay
    }
    out[i] = value * make
  }
  return out
}

/** Holds peaks at 0.95, like the server's limiter: at once down, slowly (50 ms) back up. */
function limit(samples: Float32Array, sampleRate: number) {
  const release = 1 / (0.05 * sampleRate)
  let gain = 1
  for (let i = 0; i < samples.length; i++) {
    const level = Math.abs(samples[i]!)
    const wanted = level > 0.95 ? 0.95 / level : 1
    gain = wanted < gain ? wanted : Math.min(wanted, gain + release)
    samples[i] = samples[i]! * gain
  }
}

/**
 * The samples of one window of the result, BEFORE the speed: the player speeds them up (keeping the pitch), so the
 * echo's delay and the fades are stretched by the same factor here.
 */
export function renderPreview(
  source: Float32Array,
  sampleRate: number,
  draft: Draft,
  window: Window,
): Float32Array {
  const perMs = sampleRate / 1000
  const factor = draft.speed.enabled ? draft.speed.factor : 1
  const first = draft.trim.enabled ? Math.round(draft.trim.startMs * perMs) : 0
  const end = draft.trim.enabled ? Math.round(draft.trim.endMs * perMs) : source.length
  const kept = source.subarray(first, Math.min(end, source.length))
  if (kept.length === 0) return new Float32Array()

  const times = draft.loop.enabled ? draft.loop.times : 1
  const dry = kept.length * times
  const delay = draft.echo.enabled ? Math.round(draft.echo.delayMs * factor * perMs) : 0
  const total = dry + delay

  const from = Math.max(0, Math.round(window.fromMs * factor * perMs))
  const to = Math.min(total, Math.round(window.toMs * factor * perMs))
  // Start a second earlier than the window, so the echo, the filters and the loudness followers are already
  // "running" where it begins.
  const begin = from - delay - sampleRate

  let signal = new Float32Array(Math.max(0, to - begin))
  for (let i = 0; i < signal.length; i++) {
    const at = begin + i
    if (at < 0 || at >= dry) continue
    const inside = at % kept.length
    signal[i] = kept[draft.reverse.enabled ? kept.length - 1 - inside : inside]!
  }

  let boost =
    draft.echo.enabled ||
    draft.compressor.enabled ||
    draft.chorus.enabled ||
    (draft.volume.enabled && draft.volume.db > 0)
  if (draft.gate.enabled) {
    const { threshold, range } = GATE[draft.gate.level]
    byLoudness(signal, sampleRate, 5, 150, (level) =>
      level >= threshold ? 1 : Math.max(range, Math.pow(level / threshold, 3)),
    )
  }
  if (draft.eq.enabled) {
    EQ_BANDS_HZ.forEach((hz, band) => {
      const db = draft.eq.gains[band]!
      signal = peaking(signal, sampleRate, hz, db) as Float32Array<ArrayBuffer>
      boost ||= db > 0
    })
  }

  if (draft.compressor.enabled) {
    const { threshold, ratio, makeup } = COMPRESSOR[draft.compressor.level]
    byLoudness(signal, sampleRate, 20, 250, (level) =>
      level > threshold ? makeup * Math.pow(level / threshold, 1 / ratio - 1) : makeup,
    )
  }
  if (draft.chorus.enabled) {
    signal = chorused(signal, sampleRate, draft.chorus.level, begin) as Float32Array<ArrayBuffer>
  }

  const fadeIn = draft.fade.enabled ? draft.fade.inMs * factor * perMs : 0
  const fadeOut = draft.fade.enabled ? draft.fade.outMs * factor * perMs : 0
  const volume = draft.volume.enabled ? Math.pow(10, draft.volume.db / 20) : 1

  const out = new Float32Array(Math.max(0, to - from))
  for (let i = 0; i < out.length; i++) {
    const at = from + i
    const n = at - begin
    let value = signal[n]!
    // The server's echo is one repeat: aecho=0.8:0.9:delay:decay.
    if (draft.echo.enabled) value = 0.9 * (0.8 * value + draft.echo.decay * (signal[n - delay] ?? 0))
    if (at < fadeIn) value *= at / fadeIn
    if (fadeOut > 0 && at >= total - fadeOut) value *= Math.max(0, (total - at) / fadeOut)
    out[i] = value * volume
  }
  if (boost) limit(out, sampleRate)
  return out
}

/** A small WAV file (16 bit, one channel), so an ordinary audio element can play the samples. */
export function toWav(samples: Float32Array, sampleRate: number): ArrayBuffer {
  const data = new ArrayBuffer(44 + samples.length * 2)
  const view = new DataView(data)
  const text = (at: number, value: string) => {
    for (let i = 0; i < value.length; i++) view.setUint8(at + i, value.charCodeAt(i))
  }
  text(0, 'RIFF')
  view.setUint32(4, 36 + samples.length * 2, true)
  text(8, 'WAVE')
  text(12, 'fmt ')
  view.setUint32(16, 16, true)
  view.setUint16(20, 1, true) // PCM
  view.setUint16(22, 1, true) // one channel
  view.setUint32(24, sampleRate, true)
  view.setUint32(28, sampleRate * 2, true)
  view.setUint16(32, 2, true)
  view.setUint16(34, 16, true)
  text(36, 'data')
  view.setUint32(40, samples.length * 2, true)
  for (let i = 0; i < samples.length; i++) {
    const s = Math.max(-1, Math.min(1, samples[i]!))
    view.setInt16(44 + i * 2, Math.round(s * 32767), true)
  }
  return data
}
