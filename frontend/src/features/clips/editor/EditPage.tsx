import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { useParams } from 'react-router'
import { ApiError } from '../../../shared/api/ApiError'
import { Waveform } from '../../../shared/motion/Waveform'
import { Button, LinkButton } from '../../../shared/ui/Button'
import { FormMessage } from '../../../shared/ui/FormMessage'
import { clipsApi, isActive, type Clip } from '../clipsApi'
import { formatBytes, formatDuration } from '../../../shared/format'
import { CLIPS_KEY } from '../useClips'
import {
  currentDurationMs,
  currentSizeBytes,
  editApi,
  hasAudio,
  WAVEFORM_MAX_BYTES,
  canEdit,
} from './editApi'
import {
  buildOps,
  initialDraft,
  previewGain,
  problems,
  resultDurationMs,
  type Draft,
  type ToolId,
} from './editModel'
import { EditorWave } from './EditorWave'
import { PreviewPanel } from './PreviewPanel'
import { Tools } from './Tools'
import { clipKey, useClip } from './useClip'
import styles from './EditPage.module.css'

const KNOWN_ERRORS = ['EDIT_FAILED', 'EDIT_CRASHED', 'OUTPUT_INVALID', 'OUTPUT_TOO_LARGE', 'SOURCE_MISSING']

export function EditPage() {
  const { t } = useTranslation()
  const { id = '' } = useParams()
  const clip = useClip(id)
  const [submitted, setSubmitted] = useState(false)

  return (
    <main className={styles.page}>
      <LinkButton to="/clips" variant="ghost" small className={styles.back}>
        ← {t('editor.back')}
      </LinkButton>

      {clip.isPending ? <p aria-busy="true">{t('clips.loading')}</p> : null}
      {clip.isError ? (
        <FormMessage kind="error">
          {clip.error instanceof ApiError ? clip.error.message : t('error.generic')}
        </FormMessage>
      ) : null}

      {clip.data && isActive(clip.data) ? <Working clip={clip.data} /> : null}
      {clip.data && !isActive(clip.data) ? (
        <Editor
          // A new result starts a fresh set of tools: the old numbers belonged to the old audio.
          key={`${clip.data.id}:${clip.data.state}:${clip.data.doneAt}`}
          clip={clip.data}
          submitted={submitted}
          onSubmitted={() => setSubmitted(true)}
        />
      ) : null}
    </main>
  )
}

function Working({ clip }: { clip: Clip }) {
  const { t } = useTranslation()
  return (
    <section className={styles.working} aria-live="polite">
      <h1 dir="auto">{clip.title}</h1>
      <Waveform bars={48} highlightFrom={0} highlightTo={47} />
      <p>{t(`clip.state.${clip.state}`)}</p>
      <p className={styles.muted}>
        {t(clip.state === 'QUEUED' ? 'editor.queuedNote' : 'editor.workingNote')}
      </p>
    </section>
  )
}

function Editor({
  clip,
  submitted,
  onSubmitted,
}: {
  clip: Clip
  submitted: boolean
  onSubmitted: () => void
}) {
  const { t } = useTranslation()
  const queryClient = useQueryClient()
  const durationMs = currentDurationMs(clip) ?? 0
  const sizeBytes = currentSizeBytes(clip)
  const [draft, setDraft] = useState<Draft>(() => initialDraft(durationMs))
  const [problem, setProblem] = useState<string | null>(null)
  const [playheadMs, setPlayheadMs] = useState(0)

  const drawable = hasAudio(clip) && sizeBytes != null && sizeBytes <= WAVEFORM_MAX_BYTES
  const audio = useQuery({
    queryKey: ['clip-audio', clip.id, clip.state, clip.doneAt],
    queryFn: () => editApi.audio(clip),
    enabled: drawable,
    staleTime: Infinity,
    gcTime: 0,
    retry: false,
  })

  const submit = useMutation({
    mutationFn: () => editApi.submit(clip.id, buildOps(draft)),
    onMutate: () => setProblem(null),
    onSuccess: (next) => {
      queryClient.setQueryData(clipKey(clip.id), next)
      void queryClient.invalidateQueries({ queryKey: CLIPS_KEY })
      onSubmitted()
    },
    onError: (error) => setProblem(error instanceof ApiError ? error.message : t('error.generic')),
  })

  const found = problems(draft, durationMs)
  const blocking = found.filter((p) => p !== 'nothing')
  const resultMs = resultDurationMs(draft, durationMs)
  const errorKey = clip.errorCode && KNOWN_ERRORS.includes(clip.errorCode) ? clip.errorCode : 'UNKNOWN'

  async function download() {
    const blob = await clipsApi.download(clip.id).catch((error: unknown) => {
      setProblem(error instanceof ApiError ? error.message : t('error.generic'))
      return null
    })
    if (!blob) return
    const url = URL.createObjectURL(blob)
    const link = document.createElement('a')
    link.href = url
    link.download = `${clip.title}.mp3`
    link.click()
    URL.revokeObjectURL(url)
  }

  if (!canEdit(clip)) return <FormMessage kind="error">{t('editor.cannotEdit')}</FormMessage>

  return (
    <>
      <header className={styles.head}>
        <h1 dir="auto">{clip.title}</h1>
        <p className={styles.muted}>
          {[formatDuration(durationMs), sizeBytes != null ? formatBytes(sizeBytes) : null]
            .filter(Boolean)
            .join(' · ')}
        </p>
      </header>

      {submitted && clip.state === 'DONE' && !clip.errorCode ? (
        <FormMessage kind="info">
          {t('editor.done')}{' '}
          <Button variant="ghost" onClick={() => void download()}>
            {t('clip.download')}
          </Button>
        </FormMessage>
      ) : null}
      {(submitted || clip.state === 'FAILED') && clip.errorCode ? (
        <FormMessage kind="error">{t(`clip.error.${errorKey}`)}</FormMessage>
      ) : null}
      {problem ? <FormMessage kind="error">{problem}</FormMessage> : null}

      {audio.data ? (
        <EditorWave
          blob={audio.data}
          trim={draft.trim}
          onTrim={(startMs, endMs) => setDraft((d) => ({ ...d, trim: { ...d.trim, startMs, endMs } }))}
          rate={draft.speed.enabled ? draft.speed.factor : 1}
          gain={draft.volume.enabled ? previewGain(draft.volume.db) : 1}
          onTime={setPlayheadMs}
        />
      ) : (
        <p className={styles.muted}>
          {audio.isPending && drawable
            ? t('editor.drawing')
            : audio.isError
              ? t('editor.noWave')
              : t(hasAudio(clip) ? 'editor.tooBigForWave' : 'editor.noAudio')}
        </p>
      )}

      {['pitch', 'reverse', 'loop', 'eq', 'echo', 'gate', 'compressor', 'chorus', 'denoise'].some(
        (id) => draft[id as ToolId].enabled,
      ) ? (
        <p className={styles.muted}>{t('editor.notHeard')}</p>
      ) : null}

      <Tools
        clipId={clip.id}
        canMix={clip.state === 'DONE'}
        resultMs={Math.max(0, resultMs)}
        draft={draft}
        onChange={setDraft}
      />

      <PreviewPanel
        blob={audio.data}
        draft={draft}
        sourceMs={durationMs}
        resultMs={Math.max(0, resultMs)}
        playheadMs={playheadMs}
        invalid={blocking.length > 0}
      />

      <section className={styles.summary} aria-live="polite">
        <p>{t('editor.result', { duration: formatDuration(Math.max(0, resultMs)) })}</p>
        {blocking.map((p) => (
          <FormMessage key={p} kind="error">
            {t(`editor.problem.${p}`, {
              total: Number(((draft.fade.inMs + draft.fade.outMs) / 1000).toFixed(1)),
              length: Number((Math.max(0, resultMs) / 1000).toFixed(1)),
            })}
          </FormMessage>
        ))}
        {found.includes('nothing') ? <p className={styles.muted}>{t('editor.problem.nothing')}</p> : null}
      </section>

      <div className={styles.actions}>
        <Button
          variant="primary"
          onClick={() => submit.mutate()}
          disabled={found.length > 0 || submit.isPending}
        >
          {submit.isPending ? t('auth.working') : t('editor.apply')}
        </Button>
        <LinkButton to="/clips" variant="ghost">
          {t('editor.back')}
        </LinkButton>
      </div>
    </>
  )
}
