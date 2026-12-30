import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useState, type FormEvent } from 'react'
import { useTranslation } from 'react-i18next'
import { ApiError } from '../../shared/api/ApiError'
import { Waveform } from '../../shared/motion/Waveform'
import { Button, LinkButton } from '../../shared/ui/Button'
import { FormMessage } from '../../shared/ui/FormMessage'
import { ClipPlayer } from '../../shared/media/ClipPlayer'
import { useDraft } from '../../shared/state/useDraft'
import { CHOICES, isRunning, melodyApi, melodyKey, type ChoiceName, type Choices } from './melodyApi'
import { Karaoke } from './Karaoke'
import styles from './MelodyPage.module.css'

const NAMES = Object.keys(CHOICES) as ChoiceName[]
const KNOWN_ERRORS = ['SERVICE_LIMIT', 'SERVICE_ERROR', 'QUOTA_EXCEEDED']
const AUTO: Choices = {
  mood: 'AUTO',
  speed: 'AUTO',
  style: 'AUTO',
  instrument: 'AUTO',
  maqam: 'AUTO',
}

/** Lyrics become a melody without singing, saved as a clip. */
export function MelodyPage() {
  const { t } = useTranslation()
  const queryClient = useQueryClient()
  const [lyrics, setLyrics] = useDraft('melody.lyrics', '')
  const [choices, setChoices] = useDraft<Choices>('melody.choices', AUTO)
  const [problem, setProblem] = useState<string | null>(null)
  const overview = useQuery({
    queryKey: melodyKey,
    queryFn: melodyApi.overview,
    refetchInterval: (query) => (query.state.data?.items.some(isRunning) ? 5000 : false),
  })
  const start = useMutation({
    mutationFn: () => melodyApi.start(lyrics, choices),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: melodyKey }),
    onError: (error) => setProblem(error instanceof ApiError ? error.message : t('error.generic')),
  })

  const data = overview.data
  const latest = data?.items[0]
  const busy = data?.items.some(isRunning) ?? false
  const length = [...lyrics.trim()].length
  const tooLong = data ? length > data.maxChars : false
  const blocked = busy || start.isPending || length === 0 || tooLong || data?.remainingToday === 0
  const errorKey = latest?.errorCode && KNOWN_ERRORS.includes(latest.errorCode) ? latest.errorCode : 'UNKNOWN'

  const make = () => {
    setProblem(null)
    start.mutate()
  }
  const submit = (event: FormEvent) => {
    event.preventDefault()
    make()
  }

  return (
    <div className={styles.page}>
      <h1>{t('melody.title')}</h1>
      <p className={styles.note}>{t('melody.intro')}</p>
      {overview.error ? (
        <FormMessage kind="error">
          {overview.error instanceof ApiError ? overview.error.message : t('error.generic')}
        </FormMessage>
      ) : null}
      {data && !data.available ? <FormMessage kind="error">{t('melody.unavailable')}</FormMessage> : null}

      {data?.available ? (
        <form className={styles.form} onSubmit={submit}>
          <label htmlFor="melody-lyrics">{t('melody.lyrics')}</label>
          <textarea
            id="melody-lyrics"
            className={styles.text}
            dir="auto"
            rows={6}
            value={lyrics}
            onChange={(event) => setLyrics(event.target.value)}
          />
          <p className={tooLong ? styles.over : styles.note}>
            {t('melody.count', { n: length, max: data.maxChars })}
          </p>
          <p className={styles.note}>{t('melody.privacy')}</p>

          <div className={styles.choices}>
            {NAMES.map((name) => (
              <label key={name}>
                <span>{t(`melody.choice.${name}`)}</span>
                <select
                  value={choices[name]}
                  onChange={(event) => setChoices({ ...choices, [name]: event.target.value } as Choices)}
                >
                  {CHOICES[name].map((value) => (
                    <option key={value} value={value}>
                      {t(`melody.value.${value}`)}
                    </option>
                  ))}
                </select>
              </label>
            ))}
          </div>

          {problem ? <FormMessage kind="error">{problem}</FormMessage> : null}
          <Button type="submit" variant="primary" className={styles.make} disabled={blocked}>
            {t('melody.make')}
          </Button>
          <p className={styles.note}>{t('melody.left', { n: data.remainingToday })}</p>
        </form>
      ) : null}

      {busy ? (
        <div role="status">
          <Waveform bars={32} highlightFrom={0} highlightTo={31} />
          <p className={styles.note}>{t('melody.working')}</p>
        </div>
      ) : null}
      {latest?.state === 'FAILED' ? (
        <FormMessage kind="error">{t(`melody.error.${errorKey}`)}</FormMessage>
      ) : null}
      {latest?.state === 'DONE' && latest.clipId ? (
        <div className={styles.done} role="status">
          <p>{t('melody.done')}</p>
          <p className={styles.note}>
            {NAMES.map((name) => t(`melody.value.${latest.choices[name]}`)).join(' · ')}
          </p>
          {latest.words?.length ? (
            <Karaoke key={latest.clipId} clipId={latest.clipId} lines={latest.words} />
          ) : (
            <ClipPlayer key={latest.clipId} clipId={latest.clipId} />
          )}
          <div className={styles.actions}>
            <LinkButton to="/clips" variant="ghost">
              {t('melody.toClips')}
            </LinkButton>
            <Button type="button" variant="ghost" disabled={blocked} onClick={make}>
              {t('melody.again')}
            </Button>
          </div>
        </div>
      ) : null}
    </div>
  )
}
