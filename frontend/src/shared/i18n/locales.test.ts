import { describe, expect, it } from 'vitest'
import ar from './locales/ar.json'
import en from './locales/en.json'

const english = en as Record<string, string>
const arabic = ar as Record<string, string>
const placeholders = (text: string) => (text.match(/{{\s*\w+\s*}}/g) ?? []).sort()
const hasArabicLetters = (text: string) => /[\u0600-\u06FF]/.test(text)

// The same rules as the backend MessageKeysTest: a missing or half-translated message must fail the build.
describe('translation files', () => {
  it('have exactly the same keys', () => {
    expect(Object.keys(arabic).sort()).toEqual(Object.keys(english).sort())
  })

  it('have no empty text', () => {
    for (const [key, text] of [...Object.entries(english), ...Object.entries(arabic)]) {
      expect(text.trim(), key).not.toBe('')
    }
  })

  it('use the same placeholders in both languages', () => {
    for (const key of Object.keys(english)) {
      expect(placeholders(arabic[key]), key).toEqual(placeholders(english[key]))
    }
  })

  it('write Arabic text in Arabic letters', () => {
    for (const [key, text] of Object.entries(arabic)) {
      if (key !== 'nav.language') {
        expect(hasArabicLetters(text), key).toBe(true)
      }
    }
  })

  it('write English text without Arabic letters (except the label of the Arabic switch)', () => {
    for (const [key, text] of Object.entries(english)) {
      if (key !== 'nav.language') {
        expect(hasArabicLetters(text), key).toBe(false)
      }
    }
  })
})
