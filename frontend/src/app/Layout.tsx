import { useTranslation } from 'react-i18next'
import { Outlet } from 'react-router'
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
      <footer className={styles.footer}>{t('footer.note')}</footer>
    </div>
  )
}
