import { describe, expect, it } from 'vitest'
import {
  applyDocumentLanguage,
  DEFAULT_LANGUAGE,
  directionOf,
  readSavedLanguage,
  saveLanguage,
  STORAGE_KEY,
} from './languages'

function storageWith(value: string | null) {
  return { getItem: () => value }
}

describe('language choice', () => {
  it('starts in English when nothing is saved', () => {
    expect(DEFAULT_LANGUAGE).toBe('en')
    expect(readSavedLanguage(storageWith(null))).toBe('en')
  })

  it('does not follow the browser language: the site is English until the person switches', () => {
    Object.defineProperty(window.navigator, 'language', { value: 'ar-EG', configurable: true })
    expect(readSavedLanguage(storageWith(null))).toBe('en')
  })

  it('uses the saved language', () => {
    expect(readSavedLanguage(storageWith('ar'))).toBe('ar')
    expect(readSavedLanguage(storageWith('en'))).toBe('en')
  })

  it('ignores a saved value that is not a language we have', () => {
    expect(readSavedLanguage(storageWith('fr'))).toBe('en')
    expect(readSavedLanguage(storageWith(''))).toBe('en')
  })

  it('still works when the browser blocks storage', () => {
    const blocked = {
      getItem: () => {
        throw new Error('blocked')
      },
      setItem: () => {
        throw new Error('blocked')
      },
    }
    expect(readSavedLanguage(blocked)).toBe('en')
    expect(() => saveLanguage('ar', blocked)).not.toThrow()
  })

  it('saves under one key', () => {
    let saved: [string, string] | null = null
    saveLanguage('ar', { setItem: (k, v) => (saved = [k, v]) })
    expect(saved).toEqual([STORAGE_KEY, 'ar'])
  })

  it('Arabic is right to left, English left to right', () => {
    expect(directionOf('ar')).toBe('rtl')
    expect(directionOf('en')).toBe('ltr')
  })

  it('puts the language and the direction on the html element', () => {
    const root = document.createElement('html')
    applyDocumentLanguage('ar', root)
    expect(root.lang).toBe('ar')
    expect(root.dir).toBe('rtl')
    applyDocumentLanguage('en', root)
    expect(root.lang).toBe('en')
    expect(root.dir).toBe('ltr')
  })
})
