import { useTranslation } from 'react-i18next'
import { Reveal } from '../../shared/motion/Reveal'
import { Button } from '../../shared/ui/Button'
import { FormMessage } from '../../shared/ui/FormMessage'
import { ClipCard } from './ClipCard'
import { QuotaMeter } from './QuotaMeter'
import { UploadZone } from './UploadZone'
import { useClips } from './useClips'
import styles from './ClipsPage.module.css'

export function ClipsPage() {
  const { t } = useTranslation()
  const clips = useClips()

  return (
    <main className={styles.page}>
      <h1>{t('clips.title')}</h1>
      {clips.data ? <QuotaMeter quota={clips.data.quota} /> : null}
      <UploadZone />

      {clips.isPending ? (
        <ul className={styles.list} aria-busy="true" aria-label={t('clips.loading')}>
          {[0, 1].map((i) => (
            <li key={i} className={styles.skeleton} />
          ))}
        </ul>
      ) : null}

      {clips.isError ? (
        <FormMessage kind="error">
          {t('clips.loadFailed')}{' '}
          <Button variant="ghost" onClick={() => void clips.refetch()}>
            {t('clips.retry')}
          </Button>
        </FormMessage>
      ) : null}

      {clips.data && clips.data.clips.length === 0 ? (
        <p className={styles.empty}>{t('clips.empty')}</p>
      ) : null}

      {clips.data && clips.data.clips.length > 0 ? (
        <ul className={styles.list}>
          {clips.data.clips.map((clip, index) => (
            <Reveal key={clip.id} index={Math.min(index, 5)}>
              <ClipCard clip={clip} />
            </Reveal>
          ))}
        </ul>
      ) : null}
    </main>
  )
}
