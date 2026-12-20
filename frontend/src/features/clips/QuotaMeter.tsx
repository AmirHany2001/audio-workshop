import { useTranslation } from 'react-i18next'
import type { Quota } from './clipsApi'
import { formatBytes } from '../../shared/format'
import styles from './QuotaMeter.module.css'

export function QuotaMeter({ quota }: { quota: Quota }) {
  const { t } = useTranslation()
  const clipsFraction = quota.clipsMax > 0 ? quota.clipsUsed / quota.clipsMax : 0
  const bytesFraction = quota.bytesMax > 0 ? quota.bytesUsed / quota.bytesMax : 0
  const nearlyFull = Math.max(clipsFraction, bytesFraction) >= 0.9
  return (
    <section className={styles.meter} aria-label={t('quota.title')}>
      <Row
        label={t('quota.clips', { used: quota.clipsUsed, max: quota.clipsMax })}
        fraction={clipsFraction}
      />
      <Row
        label={t('quota.space', { used: formatBytes(quota.bytesUsed), max: formatBytes(quota.bytesMax) })}
        fraction={bytesFraction}
      />
      {nearlyFull ? (
        <p className={styles.warn}>
          <span aria-hidden="true">⚠ </span>
          {t('quota.nearlyFull')}
        </p>
      ) : null}
    </section>
  )
}

function Row({ label, fraction }: { label: string; fraction: number }) {
  return (
    <div className={styles.row}>
      <span>{label}</span>
      <div className={styles.track} aria-hidden="true">
        <span style={{ inlineSize: `${Math.min(100, Math.round(fraction * 100))}%` }} />
      </div>
    </div>
  )
}
