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
  const signedIn = status === 'signedIn'
  // Only to know whether to show the admin link; a failure just means no link.
  const me = useQuery({
    queryKey: ME_KEY,
    queryFn: accountApi.me,
    enabled: status === 'signedIn',
    retry: false,
  })
  return (
    <header className={styles.header}>
      {/* The middle of the screen: the logo and the links. The language switch and Sign out sit at the edge, far from them. */}
      <div className={styles.middle}>
        <Link to="/" className={styles.logo} dir="ltr" aria-label="SPLIT">
          SPLIT
        </Link>
        <nav
          className={signedIn ? styles.tabs : `${styles.tabs} ${styles.visitor}`}
          aria-label={t('nav.main')}
        >
          {signedIn ? (
            <>
              <LinkButton to="/clips" variant="ghost">
                {t('nav.clips')}
              </LinkButton>
              <LinkButton to="/voiceover" variant="ghost">
                {t('nav.voiceover')}
              </LinkButton>
              <LinkButton to="/melody" variant="ghost">
                {t('nav.melody')}
              </LinkButton>
              {me.data?.role === 'ADMIN' ? (
                <LinkButton to="/admin" variant="ghost">
                  {t('nav.admin')}
                </LinkButton>
              ) : null}
              <LinkButton to="/account" variant="ghost">
                {t('nav.account')}
              </LinkButton>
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
      </div>
      <div className={styles.end}>
        <LanguageToggle />
        {signedIn ? (
          <Button variant="secondary" onClick={() => void signOut()}>
            {t('nav.signOut')}
          </Button>
        ) : null}
      </div>
    </header>
  )
}
