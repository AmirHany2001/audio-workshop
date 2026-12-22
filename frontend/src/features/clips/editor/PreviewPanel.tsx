import { useEffect, useRef, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { formatDuration } from '../../../shared/format'
import { Button } from '../../../shared/ui/Button'
import { FormMessage } from '../../../shared/ui/FormMessage'
import { decodeMono } from './decodeMono'
import { chain, type Draft } from './editModel'
import {
  MAX_PREVIEW_SOURCE_MS,
  PREVIEW_MS,
  blockingTools,
  renderPreview,
  toWav,
  windowFor,
  type Spot,
  type Window,
} from './preview'
import styles from './PreviewPanel.module.css'

type Props = {
  /** The audio the edit starts from; missing when it is too large to fetch. */
  blob: Blob | undefined
  draft: Draft
  sourceMs: number
  resultMs: number
  playheadMs: number
  /** The request would be refused, so there is nothing sensible to play. */
  invalid: boolean
}

const SPOTS: Spot[] = ['start', 'end', 'here']

/** Hear 20 seconds of the result before making it. Nothing is sent to the server and no clip is used up. */
export function PreviewPanel({ blob, draft, sourceMs, resultMs, playheadMs, invalid }: Props) {
  const { t } = useTranslation()
  const [url, setUrl] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const [failed, setFailed] = useState(false)
  const [playing, setPlaying] = useState<Window | null>(null)
  const decoded = useRef<{ blob: Blob; audio: ReturnType<typeof decodeMono> } | null>(null)
  const version = useRef(0)
  const speed = draft.speed.enabled ? draft.speed.factor : 1

  // A preview made before the last change would be a lie: it goes away with the change.
  const edit = JSON.stringify(draft)
  useEffect(() => {
    version.current++
    setUrl(null)
    setBusy(false)
    setPlaying(null)
  }, [edit, blob])
  useEffect(() => () => (url ? URL.revokeObjectURL(url) : undefined), [url])

  if (chain(draft).length === 0) return null

  const blocked = blockingTools(draft)
  const reason = blocked.length
    ? t('editor.preview.blocked', { tools: blocked.map((id) => t(`editor.${id}.title`)).join(', ') })
    : sourceMs > MAX_PREVIEW_SOURCE_MS
      ? t('editor.preview.tooLong')
      : !blob
        ? t('editor.preview.noAudio')
        : null

  // A short result fits in one preview: three buttons would all play the same thing.
  const short = resultMs <= PREVIEW_MS

  async function hear(spot: Spot) {
    if (!blob) return
    const mine = ++version.current
    setBusy(true)
    setFailed(false)
    setUrl(null)
    try {
      if (decoded.current?.blob !== blob) decoded.current = { blob, audio: decodeMono(blob) }
      const { samples, sampleRate } = await decoded.current.audio
      if (version.current !== mine) return
      const window = windowFor(spot, draft, sourceMs, resultMs, playheadMs)
      const out = renderPreview(samples, sampleRate, draft, window)
      setPlaying(window)
      setUrl(URL.createObjectURL(new Blob([toWav(out, sampleRate)], { type: 'audio/wav' })))
    } catch {
      decoded.current = null
      if (version.current === mine) setFailed(true)
    }
    if (version.current === mine) setBusy(false)
  }

  return (
    <section className={styles.preview} aria-label={t('editor.preview.title')}>
      <h2 className={styles.title}>{t('editor.preview.title')}</h2>
      <div className={styles.buttons}>
        {(short ? (['start'] as Spot[]) : SPOTS).map((spot) => (
          <Button
            key={spot}
            variant="ghost"
            disabled={reason !== null || invalid || busy}
            onClick={() => void hear(spot)}
          >
            {t(short ? 'editor.preview.all' : `editor.preview.${spot}`)}
          </Button>
        ))}
      </div>
      {reason ? <p className={styles.note}>{reason}</p> : null}
      {busy ? (
        <p className={styles.note} aria-busy="true">
          {t('editor.preview.working')}
        </p>
      ) : null}
      {failed ? <FormMessage kind="error">{t('editor.preview.failed')}</FormMessage> : null}
      {url && playing && !short ? (
        <p className={styles.note}>
          {t('editor.preview.range', {
            from: formatDuration(playing.fromMs),
            to: formatDuration(playing.toMs),
          })}
        </p>
      ) : null}
      {url ? (
        <audio
          controls
          autoPlay
          src={url}
          className={styles.player}
          aria-label={t('editor.preview.title')}
          // The speed tool is applied by the player, which keeps the pitch.
          onPlay={(event) => {
            event.currentTarget.preservesPitch = true
            event.currentTarget.playbackRate = speed
          }}
        />
      ) : null}
      {reason ? null : <p className={styles.note}>{t('editor.preview.note')}</p>}
    </section>
  )
}
