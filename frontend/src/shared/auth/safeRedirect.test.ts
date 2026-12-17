import { describe, expect, it } from 'vitest'
import { safeRedirect } from './safeRedirect'

describe('safeRedirect', () => {
  it('keeps a path inside the site, with its query', () => {
    expect(safeRedirect('/clips/12?tab=edit')).toBe('/clips/12?tab=edit')
  })

  it.each([
    ['https://evil.com', 'a full address'],
    ['//evil.com', 'a protocol-relative address'],
    ['/\\evil.com', 'a backslash trick'],
    ['javascript:alert(1)', 'a script address'],
    ['evil.com', 'no leading slash'],
    ['/ok\nSet-Cookie: x=1', 'a control character'],
    [undefined, 'nothing'],
    [42, 'not a string'],
  ])('refuses %s (%s) and uses the default', (target: unknown, _why: string) => {
    expect(safeRedirect(target)).toBe('/clips')
  })
})
