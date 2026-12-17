import { useTranslation } from 'react-i18next'
import { setLanguage } from '../i18n'
import type { Language } from '../i18n/languages'
import styles from './LanguageToggle.module.css'

/** One button that shows the OTHER language's name (English on an Arabic page, Arabic on an English one). */
export function LanguageToggle() {
  const { t, i18n } = useTranslation()
  const next: Language = i18n.language === 'ar' ? 'en' : 'ar'
  return (
    <button
      type="button"
      className={styles.toggle}
      onClick={() => setLanguage(next)}
      aria-label={t('nav.languageLabel')}
    >
      {t('nav.language')}
    </button>
  )
}
