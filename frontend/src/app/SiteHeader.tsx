import { useTranslation } from 'react-i18next'
import { Link } from 'react-router'
import { LanguageToggle } from '../shared/ui/LanguageToggle'
import { LinkButton } from '../shared/ui/Button'
import styles from './SiteHeader.module.css'

export function SiteHeader() {
  const { t } = useTranslation()
  return (
    <header className={styles.header}>
      <Link to="/" className={styles.logo} dir="ltr" aria-label="SPLIT">
        SPLIT
      </Link>
      <nav className={styles.nav}>
        <LanguageToggle />
        <LinkButton to="/login" variant="ghost">
          {t('nav.signIn')}
        </LinkButton>
        <LinkButton to="/register" variant="secondary">
          {t('nav.getStarted')}
        </LinkButton>
      </nav>
    </header>
  )
}
