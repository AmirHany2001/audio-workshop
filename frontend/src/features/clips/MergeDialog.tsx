import { useMutation, useQueryClient } from '@tanstack/react-query'
import { useEffect, useRef, useState } from 'react'
import { createPortal } from 'react-dom'
import { useTranslation } from 'react-i18next'
import { ApiError } from '../../shared/api/ApiError'
import { formatDuration } from '../../shared/format'
import { Button } from '../../shared/ui/Button'
import { FormMessage } from '../../shared/ui/FormMessage'
import { TextField } from '../../shared/ui/TextField'
import { clipsApi, type Clip, type Quota } from './clipsApi'
import {
  DEFAULT_CROSSFADE_MS,
  MAX_CROSSFADE_MS,
  MAX_ROWS,
  duplicate,
  move,
  problems,
  remove,
  resultLengthMs,
  type Row,
} from './mergeModel'
import { CLIPS_KEY } from './useClips'
import styles from './MergeDialog.module.css'

const STORAGE_KEY = 'merge.crossfadeMs'

function savedCrossfade(): number {
  const saved = Number(sessionStorage.getItem(STORAGE_KEY))
  return Number.isFinite(saved) &&
    saved >= 0 &&
    saved <= MAX_CROSSFADE_MS &&
    sessionStorage.getItem(STORAGE_KEY) !== null
    ? saved
    : DEFAULT_CROSSFADE_MS
}

type Props = { clips: Clip[]; chosen: string[]; quota: Quota; onClose: () => void; onDone: () => void }

/**
 * Orders the chosen clips, sets how much they overlap and names the new clip. The same clip may be in several rows
 * (a repeat). Nothing is sent until "Merge"; the new clip then appears in the list as a normal, waiting clip.
 */
export function MergeDialog({ clips, chosen, quota, onClose, onDone }: Props) {
  const { t } = useTranslation()
  const queryClient = useQueryClient()
  const nextKey = useRef(chosen.length)
  const [rows, setRows] = useState<Row[]>(() => chosen.map((clipId, key) => ({ key, clipId })))
  const [crossfadeMs, setCrossfadeMs] = useState(savedCrossfade)
  const [title, setTitle] = useState(() => t('merge.defaultTitle'))
  const [problem, setProblem] = useState<string | null>(null)
  const firstRef = useRef<HTMLInputElement>(null)
  const onCloseRef = useRef(onClose)
  useEffect(() => {
    onCloseRef.current = onClose
  })
  useEffect(() => {
    firstRef.current?.focus()
    const onKey = (event: KeyboardEvent) => {
      if (event.key === 'Escape') onCloseRef.current()
    }
    document.addEventListener('keydown', onKey)
    return () => document.removeEventListener('keydown', onKey)
  }, [])

  const byId = new Map(clips.map((clip) => [clip.id, clip]))
  const lengths = rows.map((row) => byId.get(row.clipId)?.outputDurationMs ?? 0)
  const found = problems(lengths, crossfadeMs, quota.clipsMax - quota.clipsUsed)
  const resultMs = resultLengthMs(lengths, crossfadeMs)

  const merge = useMutation({
    mutationFn: () =>
      clipsApi.merge({ clipIds: rows.map((r) => r.clipId), crossfadeMs, title: title.trim() }),
    onSuccess: () => {
      sessionStorage.setItem(STORAGE_KEY, String(crossfadeMs))
      void queryClient.invalidateQueries({ queryKey: CLIPS_KEY })
      onDone()
    },
    onError: (error) => {
      setProblem(error instanceof ApiError ? error.message : t('error.generic'))
      void queryClient.invalidateQueries({ queryKey: CLIPS_KEY })
    },
  })

  // Drawn on the body: inside a page it would sit under the footer, whatever its z-index.
  return createPortal(
    <div className={styles.backdrop} onClick={onClose}>
      <div
        className={styles.dialog}
        role="dialog"
        aria-modal="true"
        aria-labelledby="merge-title"
        onClick={(event) => event.stopPropagation()}
      >
        <h2 id="merge-title">{t('merge.title')}</h2>
        <p className={styles.note}>{t('merge.order')}</p>

        <ol className={styles.rows}>
          {rows.map((row, index) => {
            const clip = byId.get(row.clipId)
            const name = clip?.title ?? ''
            return (
              <li key={row.key} className={styles.row}>
                <span className={styles.position} aria-hidden="true">
                  {index + 1}
                </span>
                <span className={styles.name} dir="auto">
                  {name}
                  <small> · {formatDuration(clip?.outputDurationMs ?? 0)}</small>
                </span>
                <span className={styles.rowActions}>
                  <button
                    type="button"
                    aria-label={t('merge.up', { title: name })}
                    disabled={index === 0}
                    onClick={() => setRows(move(rows, index, -1))}
                  >
                    ↑
                  </button>
                  <button
                    type="button"
                    aria-label={t('merge.down', { title: name })}
                    disabled={index === rows.length - 1}
                    onClick={() => setRows(move(rows, index, 1))}
                  >
                    ↓
                  </button>
                  <button
                    type="button"
                    aria-label={t('merge.repeat', { title: name })}
                    disabled={rows.length >= MAX_ROWS}
                    onClick={() => setRows(duplicate(rows, index, nextKey.current++))}
                  >
                    ⧉
                  </button>
                  <button
                    type="button"
                    aria-label={t('merge.removeRow', { title: name })}
                    onClick={() => setRows(remove(rows, index))}
                  >
                    ✕
                  </button>
                </span>
              </li>
            )
          })}
        </ol>

        <div className={styles.field}>
          <label htmlFor="merge-crossfade">
            {t('merge.crossfade')}: {(crossfadeMs / 1000).toFixed(1)} {t('merge.seconds')}
          </label>
          <input
            id="merge-crossfade"
            type="range"
            min={0}
            max={MAX_CROSSFADE_MS}
            step={100}
            value={crossfadeMs}
            aria-describedby="merge-crossfade-help"
            onChange={(event) => setCrossfadeMs(Number(event.target.value))}
          />
          <p id="merge-crossfade-help" className={styles.note}>
            {t('merge.crossfadeHelp')}
          </p>
        </div>

        <TextField
          ref={firstRef}
          label={t('merge.name')}
          value={title}
          maxLength={200}
          onChange={(event) => setTitle(event.target.value)}
        />

        <p className={styles.result} role="status">
          {t('merge.result', { length: formatDuration(Math.max(0, resultMs)) })}
        </p>
        {found.map((code) => (
          <FormMessage key={code} kind="error">
            {t(`merge.problem.${code}`)}
          </FormMessage>
        ))}
        {problem ? <FormMessage kind="error">{problem}</FormMessage> : null}

        <div className={styles.actions}>
          <Button variant="secondary" onClick={onClose}>
            {t('clip.cancel')}
          </Button>
          <Button
            variant="primary"
            disabled={found.length > 0 || merge.isPending}
            onClick={() => {
              setProblem(null)
              merge.mutate()
            }}
          >
            {merge.isPending ? t('auth.working') : t('merge.confirm')}
          </Button>
        </div>
      </div>
    </div>,
    document.body,
  )
}
