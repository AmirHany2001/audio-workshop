import type { CSSProperties } from 'react'
import { useTranslation } from 'react-i18next'
import { barHeight } from '../../shared/motion/Waveform'
import styles from './StemDemo.module.css'

const STEMS = ['vocals', 'drums', 'bass', 'other'] as const
const BARS = 48

/** A song coming apart into its four parts, again and again. A picture only: no sound, no data. */
export function StemDemo() {
  const { t } = useTranslation()
  return (
    <figure className={styles.demo} role="img" aria-label={t('home.demo.label')}>
      {/* Time runs left to right in every language. */}
      <div className={styles.lanes} dir="ltr">
        {STEMS.map((stem, lane) => (
          <div
            key={stem}
            className={`${styles.lane} ${styles[stem]}`}
            style={{ '--lane': lane } as CSSProperties}
          >
            <span className={styles.name} dir="auto">
              {t(`home.demo.${stem}`)}
            </span>
            <span className={styles.bars}>
              {Array.from({ length: BARS }, (_, i) => (
                <i
                  key={i}
                  style={
                    {
                      '--h': barHeight(i * (lane + 2) + lane * 7).toFixed(2),
                      animationDelay: `${(-i * 0.05 - lane * 0.3).toFixed(2)}s`,
                    } as CSSProperties
                  }
                />
              ))}
            </span>
          </div>
        ))}
        <span className={styles.playhead} />
      </div>
    </figure>
  )
}
