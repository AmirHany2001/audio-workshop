export type Language = 'en' | 'ar'

/** The site starts in English, whatever the browser says. The person switches to Arabic and the choice is kept. */
export const DEFAULT_LANGUAGE: Language = 'en'
export const STORAGE_KEY = 'split.language'

export function isLanguage(value: unknown): value is Language {
  return value === 'en' || value === 'ar'
}

export function directionOf(language: Language): 'ltr' | 'rtl' {
  return language === 'ar' ? 'rtl' : 'ltr'
}

export function readSavedLanguage(storage: Pick<Storage, 'getItem'> = window.localStorage): Language {
  try {
    const saved = storage.getItem(STORAGE_KEY)
    return isLanguage(saved) ? saved : DEFAULT_LANGUAGE
  } catch {
    return DEFAULT_LANGUAGE // storage can be blocked (private mode): the site still works
  }
}

export function saveLanguage(
  language: Language,
  storage: Pick<Storage, 'setItem'> = window.localStorage,
): void {
  try {
    storage.setItem(STORAGE_KEY, language)
  } catch {
    // not saved this time; nothing else to do
  }
}

/** The page's language and direction live on <html>, so CSS (logical properties) and screen readers follow. */
export function applyDocumentLanguage(
  language: Language,
  root: HTMLElement = document.documentElement,
): void {
  root.lang = language
  root.dir = directionOf(language)
}
