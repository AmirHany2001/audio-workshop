import { useEffect, useRef, useState, type CSSProperties, type SyntheticEvent } from 'react'
import { useTranslation } from 'react-i18next'
import { formatDuration } from '../format'
import styles from './AudioPlayer.module.css'

type Props = {
  src: string
  /** The accessible name of the audio itself. */
  label: string
  autoPlay?: boolean
  onPlay?: (event: SyntheticEvent<HTMLAudioElement>) => void
  /** The position in milliseconds, told on every frame while it plays and on every jump. */
  onTime?: (ms: number) => void
}

/** The site's own player: the browser's grey one cannot be restyled. Time runs left to right in both languages. */
export function AudioPlayer({ src, label, autoPlay, onPlay, onTime }: Props) {
  const { t } = useTranslation()
  const audio = useRef<HTMLAudioElement>(null)
  const [playing, setPlaying] = useState(false)
  const [position, setPosition] = useState(0)
  const [length, setLength] = useState(0)

  // `timeupdate` comes only about four times a second, too seldom to follow syllables.
  useEffect(() => {
    if (!playing || !onTime) return
    let frame = 0
    const tick = () => {
      if (audio.current) onTime(audio.current.currentTime * 1000)
      frame = requestAnimationFrame(tick)
    }
    tick()
    return () => cancelAnimationFrame(frame)
  }, [playing, onTime])

  const toggle = () => {
    const element = audio.current
    if (!element) return
    if (playing) element.pause()
    else void element.play()
  }
  const measure = (event: SyntheticEvent<HTMLAudioElement>) => {
    const seconds = event.currentTarget.duration
    setLength(Number.isFinite(seconds) ? seconds : 0)
  }
  const done = length > 0 ? Math.min(100, (position / length) * 100) : 0

  return (
    <div className={styles.player} dir="ltr">
      <audio
        ref={audio}
        src={src}
        autoPlay={autoPlay}
        aria-label={label}
        onPlay={(event) => {
          setPlaying(true)
          onPlay?.(event)
        }}
        onPause={() => setPlaying(false)}
        onEnded={() => setPlaying(false)}
        onEmptied={() => {
          setPlaying(false)
          setPosition(0)
          setLength(0)
        }}
        onLoadedMetadata={measure}
        onDurationChange={measure}
        onTimeUpdate={(event) => {
          setPosition(event.currentTarget.currentTime)
          onTime?.(event.currentTarget.currentTime * 1000)
        }}
      />
      <button
        type="button"
        className={styles.toggle}
        onClick={toggle}
        aria-label={t(playing ? 'player.pause' : 'player.play')}
      >
        <svg viewBox="0 0 24 24" aria-hidden="true">
          {playing ? <path d="M7 5h4v14H7zM13 5h4v14h-4z" /> : <path d="M8 5l11 7-11 7z" />}
        </svg>
      </button>
      <input
        type="range"
        className={styles.seek}
        min={0}
        max={length || 1}
        step={0.1}
        value={Math.min(position, length || 1)}
        disabled={length === 0}
        aria-label={t('player.position')}
        style={{ '--done': `${done}%` } as CSSProperties}
        onChange={(event) => {
          const seconds = Number(event.target.value)
          setPosition(seconds)
          if (audio.current) audio.current.currentTime = seconds
        }}
      />
      <span className={styles.time}>
        {formatDuration(position * 1000)} / {formatDuration(length * 1000)}
      </span>
    </div>
  )
}
