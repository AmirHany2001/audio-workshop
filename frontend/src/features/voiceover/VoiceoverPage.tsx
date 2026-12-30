import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useEffect, useState, type FormEvent } from 'react'
import { useTranslation } from 'react-i18next'
import { ApiError } from '../../shared/api/ApiError'
import { Waveform } from '../../shared/motion/Waveform'
import { Button, LinkButton } from '../../shared/ui/Button'
import { FormMessage } from '../../shared/ui/FormMessage'
import { AudioPlayer } from '../../shared/ui/AudioPlayer'
import { ClipPlayer } from '../../shared/media/ClipPlayer'
import { useDraft } from '../../shared/state/useDraft'
import { isRunning, voiceoverApi, voiceoverKey, type Voice } from './voiceoverApi'
import styles from './VoiceoverPage.module.css'

// Proper names, the same in every language.
const VOICES: { id: Voice; name: string }[] = [
  { id: 'IAPETUS', name: 'Iapetus' },
  { id: 'ACHIRD', name: 'Achird' },
]
const KNOWN_ERRORS = ['SERVICE_LIMIT', 'SERVICE_ERROR', 'QUOTA_EXCEEDED']

/** Text becomes speech, saved as a clip. The work takes minutes for a long text, so the screen can be left. */
export function VoiceoverPage() {
  const { t } = useTranslation()
  const queryClient = useQueryClient()
  const [text, setText] = useDraft('voiceover.text', '')
  const [voice, setVoice] = useDraft<Voice>('voiceover.voice', 'IAPETUS')
  const [problem, setProblem] = useState<string | null>(null)
  const overview = useQuery({
    queryKey: voiceoverKey,
    queryFn: voiceoverApi.overview,
    refetchInterval: (query) => (query.state.data?.items.some(isRunning) ? 5000 : false),
  })
  const start = useMutation({
    mutationFn: () => voiceoverApi.start(text, voice),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: voiceoverKey }),
    onError: (error) => setProblem(error instanceof ApiError ? error.message : t('error.generic')),
  })

  // The sample stays for the voice and first words it was made of: hearing it again asks for nothing.
  const sampleKey = `${voice} ${[...text.trim()].slice(0, 100).join('')}`
  const [sample, setSample] = useState<{ key: string; url: string } | null>(null)
  useEffect(() => () => void (sample && URL.revokeObjectURL(sample.url)), [sample])
  const preview = useMutation({
    mutationFn: async () => {
      const audio = await voiceoverApi.preview(text, voice)
      return { key: sampleKey, url: URL.createObjectURL(audio) }
    },
    onSuccess: setSample,
    onError: (error) => setProblem(error instanceof ApiError ? error.message : t('error.generic')),
    onSettled: () => queryClient.invalidateQueries({ queryKey: voiceoverKey }),
  })
  const heard = sample?.key === sampleKey ? sample : null

  const data = overview.data
  const latest = data?.items[0]
  const busy = data?.items.some(isRunning) ?? false
  // Counted the way the server counts: characters, not UTF-16 units, without the spaces at the ends.
  const length = [...text.trim()].length
  const tooLong = data ? length > data.maxChars : false
  const noRoom = data ? !tooLong && length > data.remainingChars : false
  const errorKey = latest?.errorCode && KNOWN_ERRORS.includes(latest.errorCode) ? latest.errorCode : 'UNKNOWN'

  const submit = (event: FormEvent) => {
    event.preventDefault()
    setProblem(null)
    start.mutate()
  }

  return (
    <div className={styles.page}>
      <h1>{t('voiceover.title')}</h1>
      <p className={styles.note}>{t('voiceover.intro')}</p>
      {overview.error ? (
        <FormMessage kind="error">
          {overview.error instanceof ApiError ? overview.error.message : t('error.generic')}
        </FormMessage>
      ) : null}
      {data && !data.available ? <FormMessage kind="error">{t('voiceover.unavailable')}</FormMessage> : null}

      {data?.available ? (
        <form className={styles.form} onSubmit={submit}>
          <label htmlFor="voiceover-text">{t('voiceover.text')}</label>
          <textarea
            id="voiceover-text"
            className={styles.text}
            dir="auto"
            rows={10}
            value={text}
            onChange={(event) => setText(event.target.value)}
          />
          <p className={tooLong || noRoom ? styles.over : styles.note}>
            {t('voiceover.count', { n: length, max: data.maxChars, left: data.remainingChars })}
          </p>
          <p className={styles.note}>{t('voiceover.privacy')}</p>

          <div className={styles.voices} role="group" aria-label={t('voiceover.voice')}>
            {VOICES.map(({ id, name }) => (
              <button
                key={id}
                type="button"
                aria-pressed={voice === id}
                className={voice === id ? styles.on : ''}
                onClick={() => setVoice(id)}
              >
                <strong dir="ltr">{name}</strong>
              </button>
            ))}
          </div>

          <div className={styles.sample}>
            <Button
              type="button"
              variant="ghost"
              disabled={length === 0 || preview.isPending || !!heard || data.previewsLeft === 0}
              onClick={() => {
                setProblem(null)
                preview.mutate()
              }}
            >
              {preview.isPending ? t('voiceover.sampling') : t('voiceover.sample')}
            </Button>
            <p className={styles.note}>{t('voiceover.samplesLeft', { n: data.previewsLeft })}</p>
            {heard ? <AudioPlayer autoPlay src={heard.url} label={t('voiceover.sample')} /> : null}
          </div>

          {problem ? <FormMessage kind="error">{problem}</FormMessage> : null}
          <Button
            type="submit"
            variant="primary"
            className={styles.make}
            disabled={busy || start.isPending || length === 0 || tooLong || noRoom}
          >
            {t('voiceover.make')}
          </Button>
        </form>
      ) : null}

      {busy ? (
        <div role="status">
          <Waveform bars={32} highlightFrom={0} highlightTo={31} />
          <p className={styles.note}>{t('voiceover.working')}</p>
        </div>
      ) : null}
      {latest?.state === 'FAILED' ? (
        <FormMessage kind="error">{t(`voiceover.error.${errorKey}`)}</FormMessage>
      ) : null}
      {latest?.state === 'DONE' && latest.clipId ? (
        <div className={styles.done} role="status">
          <p>{t('voiceover.done')}</p>
          <ClipPlayer key={latest.clipId} clipId={latest.clipId} />
          <LinkButton to="/clips" variant="ghost">
            {t('voiceover.toClips')}
          </LinkButton>
        </div>
      ) : null}
    </div>
  )
}
