import { useTranslation } from 'react-i18next'
import { useAuth } from '../../shared/auth/AuthProvider'
import { Button } from '../../shared/ui/Button'
import styles from '../../shared/ui/Card.module.css'

/** Stands in until the clips list is built (the next screen). It proves the sign-in works end to end. */
export function ClipsPage() {
  const { t } = useTranslation()
  const { signOut } = useAuth()
  return (
    <main className={styles.page}>
      <section className={styles.card}>
        <h1>{t('clips.title')}</h1>
        <p className={styles.intro}>{t('clips.soon')}</p>
        <Button variant="secondary" onClick={() => void signOut()}>
          {t('nav.signOut')}
        </Button>
      </section>
    </main>
  )
}
