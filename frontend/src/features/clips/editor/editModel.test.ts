import { describe, expect, it } from 'vitest'
import {
  CATEGORIES,
  TOOL_ORDER,
  buildOps,
  chain,
  groupGain,
  withGroupGain,
  initialDraft,
  previewGain,
  problems,
  resultDurationMs,
  withTool,
  type Draft,
} from './editModel'

const base = (over: Partial<Draft> = {}): Draft => ({ ...initialDraft(60_000), ...over })

describe('buildOps', () => {
  it('sends nothing for tools that are switched off', () => {
    expect(buildOps(base())).toEqual([])
  })

  it('sends only the tools that are on, with their numbers', () => {
    const draft = base({
      trim: { enabled: true, startMs: 1000, endMs: 9000 },
      speed: { enabled: true, factor: 1.5 },
      volume: { enabled: false, db: 6 },
      normalize: { enabled: true },
    })
    expect(buildOps(draft)).toEqual([
      { type: 'TRIM', startMs: 1000, endMs: 9000 },
      { type: 'SPEED', factor: 1.5 },
      { type: 'NORMALIZE' },
    ])
  })
})

describe('resultDurationMs', () => {
  it('is the whole clip when nothing changes the length', () => {
    expect(resultDurationMs(base(), 60_000)).toBe(60_000)
  })

  it('is the kept part divided by the speed', () => {
    const draft = base({
      trim: { enabled: true, startMs: 10_000, endMs: 30_000 },
      speed: { enabled: true, factor: 2 },
    })
    expect(resultDurationMs(draft, 60_000)).toBe(10_000)
  })

  it('ignores the numbers of a tool that is off', () => {
    const draft = base({ trim: { enabled: false, startMs: 10_000, endMs: 11_000 } })
    expect(resultDurationMs(draft, 60_000)).toBe(60_000)
  })
})

describe('problems', () => {
  it('asks for at least one tool', () => {
    expect(problems(base(), 60_000)).toEqual(['nothing'])
  })

  it('accepts a normal edit', () => {
    const draft = base({ trim: { enabled: true, startMs: 0, endMs: 30_000 } })
    expect(problems(draft, 60_000)).toEqual([])
  })

  it.each([
    ['start after end', 30_000, 10_000],
    ['start equals end', 5000, 5000],
    ['end past the clip', 0, 70_000],
    ['negative start', -1, 5000],
  ])('refuses a trim with %s', (_name, startMs, endMs) => {
    expect(problems(base({ trim: { enabled: true, startMs, endMs } }), 60_000)).toContain('range')
  })

  it('refuses a result shorter than one second', () => {
    expect(problems(base({ trim: { enabled: true, startMs: 0, endMs: 900 } }), 60_000)).toContain('tooShort')
  })

  it('counts the speed when it checks the length', () => {
    const draft = base({
      trim: { enabled: true, startMs: 0, endMs: 1500 },
      speed: { enabled: true, factor: 2 },
    })
    expect(problems(draft, 60_000)).toContain('tooShort')
  })

  it.each([
    ['both zero', 0, 0],
    ['longer than the result', 20_000, 20_000],
    ['negative', -1, 1000],
  ])('refuses a fade that is %s', (_name, inMs, outMs) => {
    const draft = base({
      trim: { enabled: true, startMs: 0, endMs: 30_000 },
      fade: { enabled: true, inMs, outMs },
    })
    expect(problems(draft, 60_000)).toContain('fade')
  })

  it('allows a fade on one side only', () => {
    const draft = base({ fade: { enabled: true, inMs: 2000, outMs: 0 } })
    expect(problems(draft, 60_000)).toEqual([])
  })
})

describe('previewGain', () => {
  it('turns decibels into a player gain and never goes above 1', () => {
    expect(previewGain(0)).toBe(1)
    expect(previewGain(-20)).toBeCloseTo(0.1)
    expect(previewGain(12)).toBe(1)
  })
})

describe('the chain of chosen tools', () => {
  it('lists the tools that are on in the order the server applies them, not the order they were chosen', () => {
    let draft = initialDraft(30000)
    draft = withTool(draft, 'normalize', true)
    draft = withTool(draft, 'trim', true)
    draft = withTool(draft, 'fade', true)
    expect(chain(draft)).toEqual(['trim', 'fade', 'normalize'])
    expect(buildOps(draft).map((o) => o.type)).toEqual(['TRIM', 'FADE', 'NORMALIZE'])
  })

  it('removing a tool turns it off and keeps its numbers', () => {
    let draft = withTool(initialDraft(30000), 'fade', true)
    draft = { ...draft, fade: { ...draft.fade, inMs: 2500 } }
    draft = withTool(draft, 'fade', false)
    expect(chain(draft)).toEqual([])
    expect(draft.fade.inMs).toBe(2500)
  })

  it('every tool is in exactly one category', () => {
    const placed = CATEGORIES.flatMap((c) => c.tools).sort()
    expect(placed).toEqual([...TOOL_ORDER].sort())
  })
})

describe('the new tools', () => {
  const on = (...ids: Parameters<typeof withTool>[1][]) =>
    ids.reduce((draft, id) => withTool(draft, id, true), initialDraft(30_000))

  it('sends them with the server names, in the server order', () => {
    expect(buildOps(on('echo', 'loop', 'eq', 'reverse', 'pitch'))).toEqual([
      { type: 'PITCH', semitones: 2 },
      { type: 'REVERSE' },
      { type: 'LOOP', times: 2 },
      { type: 'EQ', gainsDb: [0, 0, 0, 0, 0, 0, 0, 0, 0, 0] },
      { type: 'ECHO', delayMs: 250, decay: 0.4 },
    ])
  })

  it('counts the loop and the echo tail in the length', () => {
    expect(resultDurationMs(on('loop', 'echo'), 30_000)).toBe(60_250)
  })

  it('finds a pitch of zero, a flat equaliser, and a reverse or loop that is too long', () => {
    const still = on('pitch')
    still.pitch.semitones = 0
    expect(problems(still, 30_000)).toContain('pitchZero')
    expect(problems(on('eq'), 30_000)).toContain('eqFlat')
    expect(problems(on('loop'), 6 * 60_000)).toContain('tooLong')
    expect(problems(on('loop'), 5 * 60_000)).not.toContain('tooLong')
    expect(problems(on('reverse'), 11 * 60_000)).toContain('tooLong')
  })

  it('moves a few bands together with a simple slider', () => {
    const gains = withGroupGain(initialDraft(1000).eq.gains, 'low', 6)
    expect(gains).toEqual([6, 6, 6, 6, 0, 0, 0, 0, 0, 0])
    expect(groupGain(gains, 'low')).toBe(6)
    expect(groupGain(gains, 'high')).toBe(0)
  })
})
