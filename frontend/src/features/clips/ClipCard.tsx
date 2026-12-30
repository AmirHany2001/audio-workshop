import { useMutation, useQueryClient } from '@tanstack/react-query'
import { useEffect, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { ApiError } from '../../shared/api/ApiError'
import { Waveform } from '../../shared/motion/Waveform'
import { Button, LinkButton } from '../../shared/ui/Button'
import { ConfirmDialog } from '../../shared/ui/ConfirmDialog'
import { FormMessage } from '../../shared/ui/FormMessage'
import { TextField } from '../../shared/ui/TextField'
import { clipsApi, isActive, type Clip } from './clipsApi'
import { formatBytes, formatDate, formatDuration } from '../../shared/format'
import { CLIPS_KEY } from './useClips'
import { AudioPlayer } from '../../shared/ui/AudioPlayer'
import styles from './ClipCard.module.css'

const KNOWN_ERRORS = ['EDIT_FAILED', 'EDIT_CRASHED', 'OUTPUT_INVALID', 'OUTPUT_TOO_LARGE', 'SOURCE_MISSING']

/** Ticking a clip to join it with others. Only finished clips can be ticked; the reason is shown when it cannot. */
export type Selection = { checked: boolean; disabled: boolean; reason: string | null; onToggle: () => void }

export function ClipCard({ clip, selection }: { clip: Clip; selection?: Selection }) {
  const { t } = useTranslation()
  const queryClient = useQueryClient()
  const [confirming, setConfirming] = useState(false)
  const [problem, setProblem] = useState<string | null>(null)
  const [audioUrl, setAudioUrl] = useState<string | null>(null)
  const [renaming, setRenaming] = useState(false)
  const [newTitle, setNewTitle] = useState(clip.title)

  // A blob address keeps the whole file in memory until it is released.
  useEffect(() => () => (audioUrl ? URL.revokeObjectURL(audioUrl) : undefined), [audioUrl])

  const remove = useMutation({
    mutationFn: () => clipsApi.remove(clip.id),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: CLIPS_KEY }),
    onError: (error) => setProblem(error instanceof ApiError ? error.message : t('error.generic')),
    onSettled: () => setConfirming(false),
  })

  const rename = useMutation({
    mutationFn: () => clipsApi.rename(clip.id, newTitle.trim()),
    onSuccess: () => {
      setRenaming(false)
      return queryClient.invalidateQueries({ queryKey: CLIPS_KEY })
    },
    onError: (error) => setProblem(error instanceof ApiError ? error.message : t('error.generic')),
  })

  const fetchFile = useMutation({
    mutationFn: () => clipsApi.download(clip.id),
    onError: (error) => setProblem(error instanceof ApiError ? error.message : t('error.generic')),
  })

  async function play() {
    setProblem(null)
    const blob = await fetchFile.mutateAsync().catch(() => null)
    if (blob) setAudioUrl(URL.createObjectURL(blob))
  }

  async function download() {
    setProblem(null)
    const blob = await fetchFile.mutateAsync().catch(() => null)
    if (!blob) return
    const url = URL.createObjectURL(blob)
    const link = document.createElement('a')
    link.href = url
    link.download = `${clip.title}.mp3`
    link.click()
    URL.revokeObjectURL(url)
  }

  const size = clip.outputSizeBytes ?? clip.sourceSizeBytes
  const duration = clip.outputDurationMs ?? clip.sourceDurationMs
  const errorKey = clip.errorCode && KNOWN_ERRORS.includes(clip.errorCode) ? clip.errorCode : 'UNKNOWN'

  return (
    <li className={`${styles.card} ${selection?.checked ? styles.cardPicked : ''}`}>
      {selection ? (
        <div className={styles.selectRow}>
          <label className={styles.select}>
            <input
              type="checkbox"
              className={styles.selectBox}
              checked={selection.checked}
              disabled={selection.disabled}
              onChange={selection.onToggle}
              aria-label={t('merge.select', { title: clip.title })}
            />
            <span className={styles.selectPill}>
              <span aria-hidden="true">{selection.checked ? '✓' : '+'}</span>
              {selection.checked ? t('merge.picked') : t('merge.pick')}
            </span>
          </label>
          {selection.reason ? <span className={styles.reason}>{selection.reason}</span> : null}
        </div>
      ) : null}
      <div className={styles.head}>
        {renaming ? (
          <form
            className={styles.rename}
            onSubmit={(event) => {
              event.preventDefault()
              setProblem(null)
              rename.mutate()
            }}
          >
            <TextField
              label={t('clip.renameLabel')}
              value={newTitle}
              maxLength={200}
              autoFocus
              onChange={(event) => setNewTitle(event.target.value)}
              onKeyDown={(event) => {
                if (event.key === 'Escape') setRenaming(false)
              }}
            />
            <div className={styles.actions}>
              <Button type="submit" variant="secondary" disabled={rename.isPending || newTitle.trim() === ''}>
                {rename.isPending ? t('auth.working') : t('clip.renameSave')}
              </Button>
              <Button variant="ghost" onClick={() => setRenaming(false)}>
                {t('clip.cancel')}
              </Button>
            </div>
          </form>
        ) : (
          <h3 dir="auto">{clip.title}</h3>
        )}
        <span className={`${styles.badge} ${clip.state === 'DONE' ? styles.done : ''}`}>
          {t(`clip.state.${clip.state}`)}
        </span>
      </div>
      <p className={styles.meta}>
        {[duration != null ? formatDuration(duration) : null, size != null ? formatBytes(size) : null]
          .filter(Boolean)
          .join(' · ')}
        {clip.state === 'DONE' && clip.expiresAt
          ? ` · ${t('clip.keptUntil', { date: formatDate(clip.expiresAt) })}`
          : ''}
      </p>

      {isActive(clip) ? (
        <Waveform bars={32} highlightFrom={0} highlightTo={31} className={styles.busy} />
      ) : null}
      {clip.state === 'FAILED' ? <FormMessage kind="error">{t(`clip.error.${errorKey}`)}</FormMessage> : null}
      {problem ? <FormMessage kind="error">{problem}</FormMessage> : null}
      {audioUrl ? <AudioPlayer autoPlay src={audioUrl} label={clip.title} /> : null}

      <div className={styles.actions}>
        {clip.state === 'UPLOADED' || clip.state === 'DONE' || clip.state === 'FAILED' ? (
          <LinkButton
            to={`/clips/${clip.id}/edit`}
            variant={clip.state === 'UPLOADED' ? 'secondary' : 'ghost'}
          >
            {clip.state === 'FAILED' ? t('clip.retryEdit') : t('clip.edit')}
          </LinkButton>
        ) : null}
        {clip.state === 'DONE' ? (
          <>
            <LinkButton to={`/clips/${clip.id}/separate`} variant="ghost">
              {t('clip.separate')}
            </LinkButton>
            <Button variant="secondary" onClick={() => void play()} disabled={fetchFile.isPending}>
              {fetchFile.isPending ? t('auth.working') : t('clip.play')}
            </Button>
            <Button variant="ghost" onClick={() => void download()} disabled={fetchFile.isPending}>
              {t('clip.download')}
            </Button>
          </>
        ) : null}
        {!isActive(clip) && !renaming ? (
          <Button
            variant="ghost"
            onClick={() => {
              setNewTitle(clip.title)
              setProblem(null)
              setRenaming(true)
            }}
          >
            {t('clip.rename')}
          </Button>
        ) : null}
        <Button variant="ghost" onClick={() => setConfirming(true)}>
          {t('clip.delete')}
        </Button>
      </div>

      {confirming ? (
        <ConfirmDialog
          title={t('clip.deleteTitle')}
          confirmLabel={t('clip.deleteConfirm')}
          cancelLabel={t('clip.cancel')}
          busy={remove.isPending}
          onConfirm={() => remove.mutate()}
          onCancel={() => setConfirming(false)}
        >
          {t('clip.deleteText', { title: clip.title })}
        </ConfirmDialog>
      ) : null}
    </li>
  )
}
