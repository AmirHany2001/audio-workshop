import { useTranslation } from 'react-i18next'
import { Link } from 'react-router'
import { useAuth } from '../shared/auth/AuthProvider'
import { LanguageToggle } from '../shared/ui/LanguageToggle'
import { Button, LinkButton } from '../shared/ui/Button'
import styles from './SiteHeader.module.css'

export function SiteHeader() {
  const { t } = useTranslation()
  const { status, signOut } = useAuth()
  return (
    <header className={styles.header}>
      <Link to="/" className={styles.logo} dir="ltr" aria-label="SPLIT">
        SPLIT
      </Link>
      <nav className={styles.nav}>
        <LanguageToggle />
        {status === 'signedIn' ? (
          <>
            <LinkButton to="/clips" variant="ghost">
              {t('nav.clips')}
            </LinkButton>
            <Button variant="secondary" onClick={() => void signOut()}>
              {t('nav.signOut')}
            </Button>
          </>
        ) : (
          <>
            <LinkButton to="/login" variant="ghost">
              {t('nav.signIn')}
            </LinkButton>
            <LinkButton to="/register" variant="secondary">
              {t('nav.getStarted')}
            </LinkButton>
          </>
        )}
      </nav>
    </header>
  )
}
