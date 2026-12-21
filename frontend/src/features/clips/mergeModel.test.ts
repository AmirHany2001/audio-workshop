import { describe, expect, it } from 'vitest'
import { duplicate, move, problems, remove, resultLengthMs, type Row } from './mergeModel'

const rows = (...ids: string[]): Row[] => ids.map((clipId, key) => ({ key, clipId }))

describe('the merge rules', () => {
  it('the result is the sum less one crossfade per join', () => {
    expect(resultLengthMs([10000, 10000, 10000], 2000)).toBe(26000)
    expect(resultLengthMs([10000, 10000], 0)).toBe(20000)
  })

  it('finds each problem the server would refuse', () => {
    expect(problems([10000], 2000, 5)).toEqual(['TOO_FEW'])
    expect(problems(Array(11).fill(10000), 0, 5)).toContain('TOO_MANY')
    expect(problems([3999, 10000], 2000, 5)).toEqual(['CLIP_TOO_SHORT'])
    expect(problems([4000, 10000], 2000, 5)).toEqual([])
    expect(problems([700000, 700000], 0, 5)).toEqual(['TOO_LONG'])
    expect(problems([10000, 10000], 2000, 0)).toEqual(['NO_CLIP_ROOM'])
  })

  it('a crossfade of 0 has no minimum length', () => {
    expect(problems([100, 100], 0, 5)).toEqual([])
  })

  it('moves a row one place and stops at the ends', () => {
    expect(move(rows('a', 'b', 'c'), 0, 1).map((r) => r.clipId)).toEqual(['b', 'a', 'c'])
    expect(move(rows('a', 'b', 'c'), 2, -1).map((r) => r.clipId)).toEqual(['a', 'c', 'b'])
    expect(move(rows('a', 'b'), 0, -1).map((r) => r.clipId)).toEqual(['a', 'b'])
    expect(move(rows('a', 'b'), 1, 1).map((r) => r.clipId)).toEqual(['a', 'b'])
  })

  it('repeats a clip right after itself, up to ten rows', () => {
    const next = duplicate(rows('a', 'b'), 0, 99)
    expect(next.map((r) => r.clipId)).toEqual(['a', 'a', 'b'])
    expect(next[1]!.key).toBe(99)
    expect(duplicate(rows(...Array(10).fill('a')), 0, 100)).toHaveLength(10)
  })

  it('removes a row without touching the others', () => {
    expect(remove(rows('a', 'b', 'c'), 1).map((r) => r.clipId)).toEqual(['a', 'c'])
  })
})
