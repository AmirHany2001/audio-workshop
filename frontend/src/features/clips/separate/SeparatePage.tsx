import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { useParams } from 'react-router'
import { ApiError } from '../../../shared/api/ApiError'
import { Waveform } from '../../../shared/motion/Waveform'
import { Button, LinkButton } from '../../../shared/ui/Button'
import { FormMessage } from '../../../shared/ui/FormMessage'
import { useClip } from '../editor/useClip'
import { StemPlayer } from './StemPlayer'
import { isRunning, separationApi, separationKey, type Mode } from './separationApi'
import styles from './SeparatePage.module.css'

const MODES: Mode[] = ['TWO', 'FOUR']
const KNOWN_ERRORS = ['TOO_LONG', 'BAD_INPUT', 'WORKER_UNAVAILABLE', 'TIMEOUT']

/** Splitting one finished clip into parts. The work takes minutes, so the screen can be left and opened again. */
export function SeparatePage() {
  const { id = '' } = useParams()
  const { t } = useTranslation()
  const queryClient = useQueryClient()
  const clip = useClip(id)
  const [chosen, setChosen] = useState<Mode | null>(null)
  const [problem, setProblem] = useState<string | null>(null)
  const overview = useQuery({
    queryKey: separationKey(id),
    queryFn: () => separationApi.overview(id),
    refetchInterval: (query) => (query.state.data?.items.some(isRunning) ? 5000 : false),
  })
  const start = useMutation({
    mutationFn: (mode: Mode) => separationApi.start(id, mode),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: separationKey(id) }),
    onError: (error) => setProblem(error instanceof ApiError ? error.message : t('error.generic')),
  })

  const data = overview.data
  // Until the person picks, show what they asked for last.
  const mode = chosen ?? data?.items[0]?.mode ?? 'TWO'
  const current = data?.items.find((item) => item.mode === mode)
  const busy = data?.items.some(isRunning) ?? false
  const loadError = clip.error ?? overview.error
  const errorKey =
    current?.errorCode && KNOWN_ERRORS.includes(current.errorCode) ? current.errorCode : 'UNKNOWN'

  return (
    <div className={styles.page}>
      <LinkButton to="/clips" variant="ghost" className={styles.back}>
        {t('separate.back')}
      </LinkButton>
      <h1>{t('separate.title')}</h1>
      {clip.data ? (
        <p className={styles.clip} dir="auto">
          {clip.data.title}
        </p>
      ) : null}
      {loadError ? (
        <FormMessage kind="error">
          {loadError instanceof ApiError ? loadError.message : t('error.generic')}
        </FormMessage>
      ) : null}
      {data && !data.available ? <FormMessage kind="error">{t('separate.unavailable')}</FormMessage> : null}

      {data && clip.data ? (
        <>
          <div className={styles.modes} role="group" aria-label={t('separate.choose')}>
            {MODES.map((option) => (
              <button
                key={option}
                type="button"
                aria-pressed={mode === option}
                className={mode === option ? styles.on : ''}
                onClick={() => {
                  setChosen(option)
                  setProblem(null)
                }}
              >
                <strong>{t(`separate.mode.${option}.name`)}</strong>
                <span>{t(`separate.mode.${option}.text`)}</span>
              </button>
            ))}
          </div>

          {current && isRunning(current) ? (
            <div role="status">
              <Waveform bars={32} highlightFrom={0} highlightTo={31} />
              <p className={styles.note}>{t('separate.working')}</p>
            </div>
          ) : null}
          {current?.state === 'FAILED' ? (
            <FormMessage kind="error">{t(`separate.error.${errorKey}`)}</FormMessage>
          ) : null}
          {current?.state === 'DONE' ? (
            <StemPlayer key={current.id} clipId={id} title={clip.data.title} item={current} />
          ) : null}

          {data.available && (!current || current.state === 'FAILED') ? (
            <div className={styles.start}>
              <Button
                disabled={busy || start.isPending || data.remainingToday === 0}
                onClick={() => {
                  setProblem(null)
                  setChosen(mode)
                  start.mutate(mode)
                }}
              >
                {start.isPending ? t('auth.working') : t('separate.start')}
              </Button>
              <p className={styles.note}>
                {busy ? t('separate.busy') : t('separate.remaining', { count: data.remainingToday })}
              </p>
            </div>
          ) : null}
          {problem ? <FormMessage kind="error">{problem}</FormMessage> : null}
        </>
      ) : null}
    </div>
  )
}
