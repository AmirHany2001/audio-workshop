import { describe, expect, it } from 'vitest'
import { initialDraft, withTool, type Draft, type ToolId } from './editModel'
import { PREVIEW_MS, blockingTools, peaking, renderPreview, toWav, windowFor } from './preview'

const on = (...ids: ToolId[]): Draft =>
  ids.reduce((draft, id) => withTool(draft, id, true), initialDraft(60_000))

/** 1000 samples a second makes one sample one millisecond. */
const ramp = (length: number) => Float32Array.from({ length }, (_, i) => (i + 1) / (length * 2))
const whole = (ms: number) => ({ fromMs: 0, toMs: ms })

describe('which tools can be heard', () => {
  it('names pitch and normalize as the ones that cannot', () => {
    expect(blockingTools(on('trim', 'pitch', 'echo', 'normalize'))).toEqual(['pitch', 'normalize'])
    expect(blockingTools(on('trim', 'fade', 'reverse', 'loop', 'eq', 'echo', 'speed', 'volume'))).toEqual([])
  })
})

describe('the window that is played', () => {
  it('is 20 seconds from the playhead, the start when it was not moved', () => {
    expect(PREVIEW_MS).toBe(20_000)
    expect(windowFor(on('fade'), 60_000, 60_000, 0)).toEqual({ fromMs: 0, toMs: 20_000 })
    expect(windowFor(on('fade'), 60_000, 60_000, 25_000)).toEqual({ fromMs: 25_000, toMs: 45_000 })
    expect(windowFor(on('reverse'), 60_000, 60_000, 0)).toEqual({ fromMs: 0, toMs: 20_000 })
  })

  it('is the last 20 seconds near the end, and all of a short result', () => {
    expect(windowFor(on('fade'), 60_000, 60_000, 60_000)).toEqual({ fromMs: 40_000, toMs: 60_000 })
    expect(windowFor(on('fade'), 8_000, 8_000, 5_000)).toEqual({ fromMs: 0, toMs: 8_000 })
  })

  it('finds the playhead of the original inside the result, after a cut, a speed or a reverse', () => {
    const cut = on('trim')
    cut.trim = { enabled: true, startMs: 10_000, endMs: 50_000 }
    expect(windowFor(cut, 60_000, 40_000, 25_000)).toEqual({ fromMs: 15_000, toMs: 35_000 })
    const fast = on('speed')
    fast.speed.factor = 2
    expect(windowFor(fast, 60_000, 30_000, 10_000).fromMs).toBe(5_000)
    expect(windowFor(on('reverse'), 60_000, 60_000, 50_000).fromMs).toBe(10_000)
  })
})

describe('the samples', () => {
  it('cuts, reverses and repeats', () => {
    const draft = on('trim', 'reverse', 'loop')
    draft.trim = { enabled: true, startMs: 2, endMs: 5 }
    const source = Float32Array.from([0.1, 0.2, 0.3, 0.4, 0.5, 0.6])
    const out = renderPreview(source, 1000, draft, whole(6))
    expect([...out].map((v) => Math.round(v * 10))).toEqual([5, 4, 3, 5, 4, 3])
  })

  it('fades in from silence and out to silence over the result', () => {
    const draft = on('fade')
    draft.fade = { enabled: true, inMs: 4, outMs: 4 }
    const out = renderPreview(new Float32Array(10).fill(0.5), 1000, draft, whole(10))
    expect(out[0]).toBe(0)
    expect(out[2]).toBeCloseTo(0.25)
    expect(out[5]).toBeCloseTo(0.5)
    expect(out[9]).toBeCloseTo(0.125)
  })

  it('adds one echo after its delay, with a tail that is heard at the end', () => {
    const draft = on('echo')
    draft.echo = { enabled: true, delayMs: 3, decay: 0.5 }
    const source = Float32Array.from([0.5, 0, 0, 0, 0])
    const out = renderPreview(source, 1000, draft, whole(8))
    expect(out).toHaveLength(8)
    expect(out[0]).toBeCloseTo(0.9 * 0.8 * 0.5)
    expect(out[3]).toBeCloseTo(0.9 * 0.5 * 0.5)
  })

  it('makes a later window the same as the same part of the whole', () => {
    const draft = on('echo', 'eq', 'loop')
    draft.eq.gains = [0, 0, 0, 0, 0, 0, 6, 0, 0, 0]
    const source = ramp(4000)
    const all = renderPreview(source, 8000, draft, whole(1250))
    const later = renderPreview(source, 8000, draft, { fromMs: 500, toMs: 750 })
    expect(later[100]).toBeCloseTo(all[4100]!, 4)
  })

  it('keeps the original length in samples when only the speed changes, for the player to speed up', () => {
    const draft = on('speed')
    draft.speed.factor = 2
    expect(renderPreview(new Float32Array(1000), 1000, draft, whole(500))).toHaveLength(1000)
  })

  it('never goes over the limit after a boost, and lowers with a cut', () => {
    const loud = on('volume')
    loud.volume.db = 12
    const out = renderPreview(new Float32Array(100).fill(0.8), 1000, loud, whole(100))
    expect(Math.max(...out)).toBeLessThanOrEqual(0.9501)
    const quiet = on('volume')
    quiet.volume.db = -6
    expect(renderPreview(new Float32Array(10).fill(0.8), 1000, quiet, whole(10))[5]).toBeCloseTo(0.401, 2)
  })

  it('boosts a tone at the band and leaves silence silent', () => {
    const tone = Float32Array.from(
      { length: 8000 },
      (_, i) => 0.1 * Math.sin((2 * Math.PI * 1000 * i) / 8000),
    )
    const boosted = peaking(tone, 8000, 1000, 6)
    expect(Math.max(...boosted.subarray(4000))).toBeCloseTo(0.2, 2)
    expect(Math.max(...peaking(new Float32Array(100), 8000, 1000, 6))).toBe(0)
  })

  it('writes a WAV header that matches the samples', () => {
    const view = new DataView(toWav(new Float32Array([0, 1, -1]), 22050))
    expect(view.byteLength).toBe(50)
    expect(view.getUint32(24, true)).toBe(22050)
    expect(view.getUint32(40, true)).toBe(6)
    expect(view.getInt16(46, true)).toBe(32767)
  })
})

describe('the ready-made effects', () => {
  const level = (samples: Float32Array) => Math.max(...samples.subarray(samples.length / 2).map(Math.abs))
  const tone = (amplitude: number) =>
    Float32Array.from({ length: 16_000 }, (_, i) => amplitude * Math.sin((2 * Math.PI * 440 * i) / 8000))
  const render = (draft: Draft, source: Float32Array) => renderPreview(source, 8000, draft, whole(2000))

  it('the gate silences what is quiet and leaves what is loud', () => {
    expect(level(render(on('gate'), tone(0.003)))).toBeLessThan(0.0005)
    expect(level(render(on('gate'), tone(0.3)))).toBeCloseTo(0.3, 1)
  })

  it('the compressor brings quiet and loud closer', () => {
    const apart = level(tone(0.6)) / level(tone(0.03))
    const together = level(render(on('compressor'), tone(0.6))) / level(render(on('compressor'), tone(0.03)))
    expect(together).toBeLessThan(apart / 2)
  })

  it('the chorus changes the sound and keeps its length', () => {
    const out = render(on('chorus'), tone(0.2))
    expect(out).toHaveLength(16_000)
    expect(out.some((v, i) => Math.abs(v - tone(0.2)[i]!) > 0.05)).toBe(true)
  })
})
