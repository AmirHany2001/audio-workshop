import { useEffect, useRef, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { ApiError } from '../../../shared/api/ApiError'
import { formatDuration } from '../../../shared/format'
import { FormMessage } from '../../../shared/ui/FormMessage'
import { mixApi, useSounds, type Sound } from './mixApi'
import styles from './SoundPicker.module.css'

type Props = { full: boolean; positionMs: number; onAdd: (sound: Sound) => void }

const categoryKey = (category: string) => `sound.category.${category.replace(/ /g, '_')}`

/** The ready-made sounds, grouped. Each can be heard here and added to the mix where the playhead stands. */
export function SoundPicker({ full, positionMs, onAdd }: Props) {
  const { t, i18n } = useTranslation()
  const sounds = useSounds(i18n.language)
  const [problem, setProblem] = useState<string | null>(null)
  const [heard, setHeard] = useState<string | null>(null)
  const audio = useRef<HTMLAudioElement | null>(null)
  const url = useRef<string | null>(null)

  useEffect(
    () => () => {
      audio.current?.pause()
      if (url.current) URL.revokeObjectURL(url.current)
    },
    [],
  )

  async function hear(sound: Sound) {
    setProblem(null)
    try {
      const blob = await mixApi.soundAudio(sound.id)
      audio.current?.pause()
      if (url.current) URL.revokeObjectURL(url.current)
      url.current = URL.createObjectURL(blob)
      audio.current = new Audio(url.current)
      setHeard(sound.id)
      audio.current.onended = () => setHeard(null)
      await audio.current.play()
    } catch (error) {
      setProblem(error instanceof ApiError ? error.message : t('error.generic'))
    }
  }

  if (sounds.isPending) return <p aria-busy="true">{t('mix.soundsLoading')}</p>
  if (sounds.isError) return <FormMessage kind="error">{t('mix.soundsFailed')}</FormMessage>

  const groups = new Map<string, Sound[]>()
  for (const sound of sounds.data) groups.set(sound.category, [...(groups.get(sound.category) ?? []), sound])

  return (
    <section className={styles.picker} aria-label={t('mix.soundsTitle')}>
      <h3>{t('mix.soundsTitle')}</h3>
      <p className={styles.note}>{t('mix.soundsHelp', { time: (positionMs / 1000).toFixed(1) })}</p>
      {problem ? <FormMessage kind="error">{problem}</FormMessage> : null}
      {[...groups.entries()].map(([category, items]) => (
        <div key={category} className={styles.group}>
          <h4>{t(categoryKey(category), { defaultValue: category })}</h4>
          <ul>
            {items.map((sound) => (
              <li key={sound.id}>
                <span className={styles.soundName} dir="auto">
                  {sound.name} <small>{formatDuration(sound.durationMs)}</small>
                </span>
                <button
                  type="button"
                  aria-label={t('mix.hear', { title: sound.name })}
                  aria-pressed={heard === sound.id}
                  onClick={() => void hear(sound)}
                >
                  ▶
                </button>
                <button
                  type="button"
                  aria-label={t('mix.addSound', { title: sound.name })}
                  disabled={full}
                  onClick={() => onAdd(sound)}
                >
                  {t('mix.add')}
                </button>
              </li>
            ))}
          </ul>
        </div>
      ))}
      {full ? <p className={styles.note}>{t('mix.full')}</p> : null}
    </section>
  )
}
