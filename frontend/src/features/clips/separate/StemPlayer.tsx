import { useMutation, useQueryClient } from '@tanstack/react-query'
import { useEffect, useRef, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { ApiError } from '../../../shared/api/ApiError'
import { formatDuration } from '../../../shared/format'
import { Waveform } from '../../../shared/motion/Waveform'
import { Button } from '../../../shared/ui/Button'
import { FormMessage } from '../../../shared/ui/FormMessage'
import { createMixPlayer, type MixPlayer } from '../mix/mixPlayer'
import { CLIPS_KEY } from '../useClips'
import { separationApi, separationKey, type Separation, type StemName } from './separationApi'
import styles from './SeparatePage.module.css'

type Level = { gain: number; muted: boolean; solo: boolean }
const UNCHANGED: Level = { gain: 1, muted: false, solo: false }
const ORDER: StemName[] = ['vocals', 'music', 'drums', 'bass', 'other']

/** The parts of one finished separation, played together so muting one is heard at once. */
export function StemPlayer({ clipId, title, item }: { clipId: string; title: string; item: Separation }) {
  const { t } = useTranslation()
  const queryClient = useQueryClient()
  const stems = [...item.stems].sort((a, b) => ORDER.indexOf(a.name) - ORDER.indexOf(b.name))
  const lengthMs = Math.max(0, ...stems.map((stem) => stem.durationMs))
  const player = useRef<MixPlayer | null>(null)
  const [buffers, setBuffers] = useState<AudioBuffer[] | null>(null)
  const [failed, setFailed] = useState(false)
  const [levels, setLevels] = useState<Partial<Record<StemName, Level>>>({})
  const [playing, setPlaying] = useState(false)
  const [position, setPosition] = useState(0)
  const [problem, setProblem] = useState<string | null>(null)

  const names = stems.map((stem) => stem.name).join()
  useEffect(() => {
    let gone = false
    let current: MixPlayer
    try {
      current = createMixPlayer()
    } catch {
      setFailed(true)
      return
    }
    player.current = current
    Promise.all(
      (names.split(',') as StemName[]).map(async (name) => {
        const blob = await separationApi.audio(item.id, name)
        return current.decode(await blob.arrayBuffer())
      }),
    )
      .then((decoded) => !gone && setBuffers(decoded))
      .catch(() => !gone && setFailed(true))
    return () => {
      gone = true
      player.current = null
      current.close()
    }
  }, [item.id, names])

  const anySolo = stems.some((stem) => levels[stem.name]?.solo)
  function gainOf(name: StemName) {
    const level = levels[name] ?? UNCHANGED
    return level.muted || (anySolo && !level.solo) ? 0 : level.gain
  }

  useEffect(() => {
    stems.forEach((stem, key) => player.current?.setGain(key, gainOf(stem.name)))
  })

  useEffect(() => {
    if (!playing) return
    let frame = 0
    const tick = () => {
      setPosition(player.current?.positionMs() ?? 0)
      frame = requestAnimationFrame(tick)
    }
    frame = requestAnimationFrame(tick)
    return () => cancelAnimationFrame(frame)
  }, [playing])

  function play(fromMs: number) {
    if (!player.current || !buffers) return
    setPlaying(true)
    void player.current.play(
      stems.map((stem, key) => ({ key, buffer: buffers[key], gain: gainOf(stem.name), startMs: 0 })),
      fromMs,
      () => setPlaying(false),
    )
  }

  function stop() {
    player.current?.stop()
    setPosition(player.current?.positionMs() ?? 0)
    setPlaying(false)
  }

  function change(name: StemName, patch: Partial<Level>) {
    setLevels((all) => ({ ...all, [name]: { ...(all[name] ?? UNCHANGED), ...patch } }))
  }

  const save = useMutation({
    mutationFn: (name: StemName) =>
      separationApi.save(item.id, name, `${title} (${t(`separate.stem.${name}`)})`.slice(0, 200)),
    onSuccess: () =>
      Promise.all([
        queryClient.invalidateQueries({ queryKey: separationKey(clipId) }),
        queryClient.invalidateQueries({ queryKey: CLIPS_KEY }),
      ]),
    onError: (error) => setProblem(error instanceof ApiError ? error.message : t('error.generic')),
  })

  return (
    <div className={styles.result}>
      {failed ? <FormMessage kind="error">{t('separate.cannotPlay')}</FormMessage> : null}
      {!buffers && !failed ? (
        <p className={styles.note} role="status">
          {t('separate.loading')}
        </p>
      ) : null}
      <div className={styles.transport}>
        <Button
          onClick={() => (playing ? stop() : play(position >= lengthMs - 100 ? 0 : position))}
          disabled={!buffers}
        >
          {playing ? t('separate.stop') : t('separate.play')}
        </Button>
        <label className={styles.seek} dir="ltr">
          <input
            type="range"
            min={0}
            max={lengthMs}
            step={100}
            value={Math.min(position, lengthMs)}
            aria-label={t('separate.position')}
            disabled={!buffers}
            onChange={(event) => {
              const ms = Number(event.target.value)
              setPosition(ms)
              if (playing) play(ms)
            }}
          />
          <output>
            {formatDuration(position)} / {formatDuration(lengthMs)}
          </output>
        </label>
      </div>

      <ul className={styles.stems}>
        {stems.map((stem) => {
          const name = t(`separate.stem.${stem.name}`)
          const level = levels[stem.name] ?? UNCHANGED
          return (
            <li
              key={stem.name}
              className={`${styles.stem} ${gainOf(stem.name) === 0 ? styles.silent : ''}`}
              aria-label={name}
            >
              <span className={styles.name}>{name}</span>
              <span className={styles.toggles}>
                <button
                  type="button"
                  aria-pressed={level.muted}
                  aria-label={t('mix.mute', { title: name })}
                  className={level.muted ? styles.on : ''}
                  onClick={() => change(stem.name, { muted: !level.muted })}
                >
                  M
                </button>
                <button
                  type="button"
                  aria-pressed={level.solo}
                  aria-label={t('mix.solo', { title: name })}
                  className={level.solo ? styles.on : ''}
                  onClick={() => change(stem.name, { solo: !level.solo })}
                >
                  S
                </button>
              </span>
              <input
                type="range"
                className={styles.level}
                min={0}
                max={150}
                value={Math.round(level.gain * 100)}
                aria-label={t('mix.levelOf', { title: name })}
                onChange={(event) => change(stem.name, { gain: Number(event.target.value) / 100 })}
              />
              {stem.saved ? (
                <span className={styles.saved}>{t('separate.saved')}</span>
              ) : (
                <Button
                  variant="ghost"
                  aria-label={t('separate.saveStem', { name })}
                  disabled={save.isPending}
                  onClick={() => {
                    setProblem(null)
                    save.mutate(stem.name)
                  }}
                >
                  {t('separate.save')}
                </Button>
              )}
            </li>
          )
        })}
      </ul>
      {problem ? <FormMessage kind="error">{problem}</FormMessage> : null}
      <p className={styles.note}>{t('separate.keptFor')}</p>
      {!buffers && !failed ? <Waveform bars={32} highlightFrom={0} highlightTo={31} /> : null}
    </div>
  )
}
