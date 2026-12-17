import { useEffect, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Waveform } from '../motion/Waveform'
import styles from './SessionLoading.module.css'

/** Shown while the session is being restored. After a few seconds it says why: the free server may be asleep. */
export function SessionLoading() {
  const { t } = useTranslation()
  const [slow, setSlow] = useState(false)
  useEffect(() => {
    const timer = window.setTimeout(() => setSlow(true), 4000)
    return () => window.clearTimeout(timer)
  }, [])
  return (
    <main className={styles.page} aria-busy="true">
      <Waveform />
      <p role="status">{slow ? t('session.waking') : t('session.loading')}</p>
    </main>
  )
}
