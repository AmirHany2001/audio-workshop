import { useTranslation } from 'react-i18next'
import { Link, Outlet } from 'react-router'
import { ParallaxWaves } from '../shared/motion/ParallaxWaves'
import { SiteHeader } from './SiteHeader'
import styles from './Layout.module.css'

export function Layout() {
  const { t } = useTranslation()
  return (
    <div className={styles.shell}>
      <ParallaxWaves />
      <SiteHeader />
      <div className={styles.content}>
        <Outlet />
      </div>
      <footer className={styles.footer}>
        <p>{t('footer.note')}</p>
        <nav className={styles.legal} aria-label={t('footer.legal')}>
          <Link to="/privacy">{t('footer.privacy')}</Link>
          <Link to="/terms">{t('footer.terms')}</Link>
        </nav>
      </footer>
    </div>
  )
}
