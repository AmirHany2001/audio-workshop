import { useQueryClient } from '@tanstack/react-query'
import { useRef, useState, type DragEvent } from 'react'
import { useTranslation } from 'react-i18next'
import { ApiError } from '../../shared/api/ApiError'
import { Waveform } from '../../shared/motion/Waveform'
import { Button } from '../../shared/ui/Button'
import { FormMessage } from '../../shared/ui/FormMessage'
import { clipsApi } from './clipsApi'
import { formatBytes } from '../../shared/format'
import { ALLOWED_EXTENSIONS, validateFile } from './validateFile'
import { CLIPS_KEY } from './useClips'
import styles from './UploadZone.module.css'

type State = { kind: 'idle' } | { kind: 'uploading'; name: string; size: number; progress: number }

const BARS = 40

/** One file at a time: the quota counts the upload in progress, so parallel uploads would only multiply errors. */
export function UploadZone() {
  const { t } = useTranslation()
  const queryClient = useQueryClient()
  const input = useRef<HTMLInputElement>(null)
  const controller = useRef<AbortController | null>(null)
  const [state, setState] = useState<State>({ kind: 'idle' })
  const [error, setError] = useState<string | null>(null)
  const [dragging, setDragging] = useState(false)

  async function start(file: File) {
    setError(null)
    const problem = validateFile(file)
    if (problem) {
      setError(t(problem, { extensions: ALLOWED_EXTENSIONS.join(', ') }))
      return
    }
    controller.current = new AbortController()
    setState({ kind: 'uploading', name: file.name, size: file.size, progress: 0 })
    try {
      await clipsApi.upload(file, {
        signal: controller.current.signal,
        onProgress: (progress) => setState((s) => (s.kind === 'uploading' ? { ...s, progress } : s)),
      })
      await queryClient.invalidateQueries({ queryKey: CLIPS_KEY })
    } catch (failure) {
      if (failure instanceof DOMException && failure.name === 'AbortError') {
        setError(t('upload.cancelled'))
      } else {
        setError(failure instanceof ApiError ? failure.message : t('error.generic'))
        // The quota may have changed (a reservation was released): show the real numbers.
        void queryClient.invalidateQueries({ queryKey: CLIPS_KEY })
      }
    } finally {
      setState({ kind: 'idle' })
      if (input.current) input.current.value = ''
    }
  }

  function onDrop(event: DragEvent) {
    event.preventDefault()
    setDragging(false)
    const file = event.dataTransfer.files[0]
    if (file && state.kind === 'idle') void start(file)
  }

  if (state.kind === 'uploading') {
    const percent = Math.round(state.progress * 100)
    return (
      <section className={styles.zone} aria-label={t('upload.title')}>
        <p className={styles.name} dir="auto">
          {state.name} <span className={styles.muted}>({formatBytes(state.size)})</span>
        </p>
        <Waveform
          bars={BARS}
          highlightFrom={0}
          highlightTo={Math.max(0, Math.round(state.progress * BARS) - 1)}
        />
        <div
          role="progressbar"
          aria-valuemin={0}
          aria-valuemax={100}
          aria-valuenow={percent}
          aria-label={t('upload.progress')}
          className={styles.bar}
        >
          <span style={{ inlineSize: `${percent}%` }} />
        </div>
        <p role="status" className={styles.muted}>
          {percent < 100 ? t('upload.sending', { percent }) : t('upload.checking')}
        </p>
        <Button variant="ghost" onClick={() => controller.current?.abort()}>
          {t('upload.cancel')}
        </Button>
      </section>
    )
  }

  return (
    <section className={styles.wrapper}>
      <div
        className={`${styles.zone} ${dragging ? styles.dragging : ''}`}
        onDragOver={(event) => {
          event.preventDefault()
          setDragging(true)
        }}
        onDragLeave={() => setDragging(false)}
        onDrop={onDrop}
      >
        <h2>{t('upload.title')}</h2>
        <p className={styles.muted}>{t('upload.hint', { extensions: ALLOWED_EXTENSIONS.join(', ') })}</p>
        <Button variant="primary" onClick={() => input.current?.click()}>
          {t('upload.choose')}
        </Button>
        <input
          ref={input}
          type="file"
          hidden
          accept={ALLOWED_EXTENSIONS.map((e) => `.${e}`).join(',')}
          aria-label={t('upload.choose')}
          onChange={(event) => {
            const file = event.target.files?.[0]
            if (file) void start(file)
          }}
        />
      </div>
      {error ? <FormMessage kind="error">{error}</FormMessage> : null}
    </section>
  )
}
