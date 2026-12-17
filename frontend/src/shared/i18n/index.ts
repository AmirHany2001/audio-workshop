import i18n from 'i18next'
import { initReactI18next } from 'react-i18next'
import ar from './locales/ar.json'
import en from './locales/en.json'
import { applyDocumentLanguage, readSavedLanguage, saveLanguage, type Language } from './languages'

const initial = readSavedLanguage()

void i18n.use(initReactI18next).init({
  resources: { en: { translation: en }, ar: { translation: ar } },
  lng: initial,
  fallbackLng: 'en',
  interpolation: { escapeValue: false }, // React already escapes
  returnNull: false,
})

applyDocumentLanguage(initial)

export function setLanguage(language: Language): void {
  void i18n.changeLanguage(language)
  saveLanguage(language)
  applyDocumentLanguage(language)
}

export default i18n
