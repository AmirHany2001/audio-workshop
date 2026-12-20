import { useQuery } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { Link } from 'react-router'
import { accountApi, ME_KEY } from '../features/account/accountApi'
import { useAuth } from '../shared/auth/AuthProvider'
import { LanguageToggle } from '../shared/ui/LanguageToggle'
import { Button, LinkButton } from '../shared/ui/Button'
import styles from './SiteHeader.module.css'

export function SiteHeader() {
  const { t } = useTranslation()
  const { status, signOut } = useAuth()
  // Only to know whether to show the admin link; a failure just means no link.
  const me = useQuery({
    queryKey: ME_KEY,
    queryFn: accountApi.me,
    enabled: status === 'signedIn',
    retry: false,
  })
  return (
    <header className={styles.header}>
      <Link to="/" className={styles.logo} dir="ltr" aria-label="SPLIT">
        SPLIT
      </Link>
      {status === 'signedIn' ? (
        // The tabs sit next to the logo; sign out is at the far end, away from them, so it is never hit by mistake.
        <nav className={styles.tabs} aria-label={t('nav.main')}>
          <LinkButton to="/clips" variant="ghost">
            {t('nav.clips')}
          </LinkButton>
          {me.data?.role === 'ADMIN' ? (
            <LinkButton to="/admin" variant="ghost">
              {t('nav.admin')}
            </LinkButton>
          ) : null}
          <LinkButton to="/account" variant="ghost">
            {t('nav.account')}
          </LinkButton>
        </nav>
      ) : null}
      <div className={status === 'signedIn' ? styles.end : styles.nav}>
        <LanguageToggle />
        {status === 'signedIn' ? (
          <Button variant="secondary" onClick={() => void signOut()}>
            {t('nav.signOut')}
          </Button>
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
      </div>
    </header>
  )
}
