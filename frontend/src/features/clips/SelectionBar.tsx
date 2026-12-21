import { useTranslation } from 'react-i18next'
import { Button } from '../../shared/ui/Button'
import styles from './SelectionBar.module.css'

type Props = { count: number; onMerge: () => void; onMix: () => void; onClear: () => void }

/** Appears under the list while clips are ticked. It tells the screen reader how many are chosen. */
export function SelectionBar({ count, onMerge, onMix, onClear }: Props) {
  const { t } = useTranslation()
  return (
    <section className={styles.bar} aria-label={t('merge.barLabel')}>
      <p className={styles.count} role="status" aria-live="polite">
        {t('merge.selected', { count })}
      </p>
      <div className={styles.actions}>
        <Button variant="primary" onClick={onMerge} disabled={count < 2}>
          {t('merge.button')}
        </Button>
        <Button variant="secondary" onClick={onMix}>
          {t('mix.button')}
        </Button>
        <Button variant="ghost" onClick={onClear}>
          {t('merge.clear')}
        </Button>
      </div>
      {count < 2 ? <p className={styles.hint}>{t('merge.pickTwo')}</p> : null}
      <p className={styles.hint}>{t('mix.barHint')}</p>
    </section>
  )
}
