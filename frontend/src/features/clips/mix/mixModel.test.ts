import { describe, expect, it } from 'vitest'
import {
  audible,
  draggedStart,
  msAtPointer,
  parseSeconds,
  peaksOf,
  problems,
  resultLengthMs,
  shifted,
  snapped,
  toRequest,
  type Row,
} from './mixModel'

const row = (over: Partial<Row> = {}): Row => ({
  key: 1,
  kind: 'clip',
  refId: 'c1',
  name: 'Song',
  durationMs: 10000,
  gain: 1,
  startMs: 0,
  muted: false,
  solo: false,
  ...over,
})

describe('what is heard', () => {
  it('a muted row is silent', () => {
    expect(audible([row(), row({ key: 2, muted: true })]).map((r) => r.key)).toEqual([1])
  })

  it('when a row is solo only the solo rows are heard, and a muted solo row stays silent', () => {
    const rows = [row({ key: 1 }), row({ key: 2, solo: true }), row({ key: 3, solo: true, muted: true })]
    expect(audible(rows).map((r) => r.key)).toEqual([2])
  })
})

describe('the length and the rules', () => {
  it('the result lasts until the latest end', () => {
    expect(resultLengthMs([row({ durationMs: 10000 }), row({ durationMs: 2000, startMs: 12000 })])).toBe(
      14000,
    )
    expect(resultLengthMs([row({ durationMs: 10000 }), row({ durationMs: 2000, startMs: 1000 })])).toBe(10000)
  })

  it('finds each problem the server would refuse, counting only what is heard', () => {
    expect(problems([row()], 5)).toEqual(['TOO_FEW'])
    expect(problems([row(), row({ muted: true })], 5)).toEqual(['TOO_FEW'])
    expect(problems([row({ kind: 'sound' }), row({ kind: 'sound' })], 5)).toEqual(['NO_CLIP'])
    expect(problems([row(), row({ kind: 'sound' })], 5)).toEqual([])
    expect(
      problems(
        Array.from({ length: 11 }, () => row()),
        5,
      ),
    ).toEqual(['TOO_MANY'])
    expect(problems([row(), row({ startMs: 1190001 })], 5)).toEqual(['TOO_LONG'])
    expect(problems([row(), row()], 0)).toEqual(['NO_CLIP_ROOM'])
  })
})

describe('the request', () => {
  it('sends only what is heard, a clip by clipId and a sound by soundId, with the level and the start', () => {
    const rows = [
      row({ key: 1, refId: 'c1' }),
      row({ key: 2, kind: 'sound', refId: 's9', gain: 0.8, startMs: 12400 }),
      row({ key: 3, refId: 'c2', muted: true }),
    ]
    expect(toRequest(rows, 'Mix')).toEqual({
      inputs: [
        { clipId: 'c1', gain: 1, startMs: 0 },
        { soundId: 's9', gain: 0.8, startMs: 12400 },
      ],
      title: 'Mix',
    })
  })
})

describe('the start time', () => {
  it('moves earlier or later by a step and stays between 0 and 20 minutes', () => {
    expect(shifted(12400, 100)).toBe(12500)
    expect(shifted(12400, -100)).toBe(12300)
    expect(shifted(50, -100)).toBe(0)
    expect(shifted(1199950, 100)).toBe(1200000)
  })

  it('reads seconds typed by the person, with a comma too', () => {
    expect(parseSeconds('12.4')).toBe(12400)
    expect(parseSeconds('12,4')).toBe(12400)
    expect(parseSeconds(' 0 ')).toBe(0)
    expect(parseSeconds('')).toBeNull()
    expect(parseSeconds('abc')).toBeNull()
    expect(parseSeconds('-3')).toBeNull()
    expect(parseSeconds('99999')).toBe(1200000)
  })
})

describe('the picture of the sound', () => {
  it('takes the loudest sample of each part, as a positive number up to 1', () => {
    const samples = new Float32Array([0.1, -0.5, 0.2, 0.2, -1.5, 0.3, 0, 0])
    const peaks = peaksOf(samples, 4)
    expect(peaks[0]).toBe(0.5)
    expect(peaks[1]).toBeCloseTo(0.2)
    expect(peaks.slice(2)).toEqual([1, 0])
    expect(peaksOf(new Float32Array(), 4)).toEqual([])
  })
})

describe('dragging', () => {
  it('snaps to a tenth of a second', () => {
    expect(snapped(14873)).toBe(14900)
    expect(snapped(14849)).toBe(14800)
  })

  it('finds the moment under the pointer and keeps it inside the timeline', () => {
    expect(msAtPointer(600, 100, 1000, 20000)).toBe(10000)
    expect(msAtPointer(50, 100, 1000, 20000)).toBe(0)
    expect(msAtPointer(5000, 100, 1000, 20000)).toBe(20000)
    expect(msAtPointer(300, 100, 0, 20000)).toBe(0)
  })

  it('moves a block by the distance of the pointer and keeps it from leaving the timeline', () => {
    // 1000 px is 20 s, so 50 px is 1 s
    expect(draggedStart(5000, 50, 1000, 20000, 2000)).toBe(6000)
    expect(draggedStart(5000, -50, 1000, 20000, 2000)).toBe(4000)
    expect(draggedStart(5000, -900, 1000, 20000, 2000)).toBe(0)
    expect(draggedStart(5000, 900, 1000, 20000, 2000)).toBe(18000)
    expect(draggedStart(5030, 0, 1000, 20000, 2000)).toBe(5030)
    expect(draggedStart(5000, 10, 0, 20000, 2000)).toBe(5000)
  })
})
