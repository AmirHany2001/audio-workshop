import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { useNavigate } from 'react-router'
import { Reveal } from '../../shared/motion/Reveal'
import { Button } from '../../shared/ui/Button'
import { FormMessage } from '../../shared/ui/FormMessage'
import { ClipCard } from './ClipCard'
import { MergeDialog } from './MergeDialog'
import { SelectionBar } from './SelectionBar'
import { MAX_ROWS } from './mergeModel'
import { QuotaMeter } from './QuotaMeter'
import { UploadZone } from './UploadZone'
import { useClips } from './useClips'
import styles from './ClipsPage.module.css'

export function ClipsPage() {
  const { t } = useTranslation()
  const clips = useClips()
  const navigate = useNavigate()
  // The ids in the order they were ticked: that is the first order of the merge. A clip that is gone or not finished
  // any more is dropped here, so the list can refresh by itself without leaving a stale tick.
  const [ticked, setTicked] = useState<string[]>([])
  const [merging, setMerging] = useState(false)
  const ready = new Set((clips.data?.clips ?? []).filter((c) => c.state === 'DONE').map((c) => c.id))
  const chosen = ticked.filter((id) => ready.has(id))
  const toggle = (id: string) =>
    setTicked(chosen.includes(id) ? chosen.filter((x) => x !== id) : [...chosen, id])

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
              <ClipCard
                clip={clip}
                selection={{
                  checked: chosen.includes(clip.id),
                  disabled: clip.state !== 'DONE' || (!chosen.includes(clip.id) && chosen.length >= MAX_ROWS),
                  reason:
                    chosen.length === 0
                      ? null
                      : clip.state !== 'DONE'
                        ? t('merge.notReady')
                        : !chosen.includes(clip.id) && chosen.length >= MAX_ROWS
                          ? t('merge.tooMany', { max: MAX_ROWS })
                          : null,
                  onToggle: () => toggle(clip.id),
                }}
              />
            </Reveal>
          ))}
        </ul>
      ) : null}

      {chosen.length > 0 ? (
        <SelectionBar
          count={chosen.length}
          onMerge={() => setMerging(true)}
          onMix={() => void navigate(`/mix?clips=${chosen.join(',')}`)}
          onClear={() => setTicked([])}
        />
      ) : null}
      {merging && clips.data ? (
        <MergeDialog
          clips={clips.data.clips}
          chosen={chosen}
          quota={clips.data.quota}
          onClose={() => setMerging(false)}
          onDone={() => {
            setMerging(false)
            setTicked([])
          }}
        />
      ) : null}
    </main>
  )
}
