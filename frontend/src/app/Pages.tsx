import { useTranslation } from 'react-i18next'
import { LinkButton } from '../shared/ui/Button'
import styles from './Pages.module.css'

/** Stands in for the screens that the next steps build (sign in, register, clips). */
export function ComingNext() {
  const { t } = useTranslation()
  return (
    <main className={styles.page}>
      <h1>{t('placeholder.title')}</h1>
      <p>{t('placeholder.text')}</p>
      <LinkButton to="/" variant="secondary">
        {t('placeholder.back')}
      </LinkButton>
    </main>
  )
}

export function NotFound() {
  const { t } = useTranslation()
  return (
    <main className={styles.page}>
      <h1>{t('notFound.title')}</h1>
      <LinkButton to="/" variant="secondary">
        {t('notFound.back')}
      </LinkButton>
    </main>
  )
}
