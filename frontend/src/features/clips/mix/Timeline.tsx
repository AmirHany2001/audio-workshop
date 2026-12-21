import { useRef, type KeyboardEvent, type PointerEvent } from 'react'
import { useTranslation } from 'react-i18next'
import { MAX_RESULT_MS, SNAP_MS, msAtPointer, secondsText, shifted, type Row } from './mixModel'
import { Shape } from './Shape'
import { useBlockDrag } from './useBlockDrag'
import styles from './Timeline.module.css'

type Props = {
  /** The row whose picture is drawn: the longest clip. */
  main: Row | null
  mainPeaks: number[] | null
  sounds: Row[]
  timelineMs: number
  positionMs: number
  selectedKey: number | null
  onSeek: (ms: number, phase: 'move' | 'end') => void
  onMove: (key: number, startMs: number) => void
  onSelect: (key: number) => void
}

type TagProps = {
  row: Row
  timelineMs: number
  lane: React.RefObject<HTMLElement | null>
  selected: boolean
  onMove: (startMs: number) => void
  onSelect: () => void
}

/** A sound laid on the timeline: a tag you drag sideways, and a dotted line down to the picture. */
function Tag({ row, timelineMs, lane, selected, onMove, onSelect }: TagProps) {
  const { t } = useTranslation()
  const drag = useBlockDrag({
    startMs: row.startMs,
    durationMs: row.durationMs,
    timelineMs,
    lane,
    onMove,
    onGrab: onSelect,
  })
  const left = (row.startMs / timelineMs) * 100

  function key(event: KeyboardEvent<HTMLElement>) {
    const step = event.shiftKey ? 10 * SNAP_MS : SNAP_MS
    const delta = event.key === 'ArrowRight' ? step : event.key === 'ArrowLeft' ? -step : 0
    if (delta === 0) return
    event.preventDefault()
    onMove(shifted(row.startMs, delta))
  }

  return (
    <div
      className={`${styles.marker} ${left > 70 ? styles.flip : ''}`}
      style={{ insetInlineStart: `${left}%` }}
    >
      <div
        role="slider"
        tabIndex={0}
        aria-label={t('mix.markerOf', { title: row.name })}
        aria-valuemin={0}
        aria-valuemax={MAX_RESULT_MS}
        aria-valuenow={row.startMs}
        aria-valuetext={t('mix.markerAt', { time: secondsText(row.startMs) })}
        className={`${styles.tag} ${selected ? styles.selected : ''}`}
        onKeyDown={key}
        onFocus={onSelect}
        {...drag}
      >
        {row.name}
      </div>
      <div className={styles.stem} aria-hidden="true" />
    </div>
  )
}

/**
 * The top timeline: the picture of the main clip, the playhead (click the picture or drag the round handle), and
 * every ready-made sound as a tag standing at the second it starts. It is always drawn left to right.
 */
export function Timeline({
  main,
  mainPeaks,
  sounds,
  timelineMs,
  positionMs,
  selectedKey,
  onSeek,
  onMove,
  onSelect,
}: Props) {
  const { t } = useTranslation()
  const lane = useRef<HTMLDivElement>(null)

  function at(event: PointerEvent<HTMLElement>) {
    const rect = lane.current?.getBoundingClientRect()
    return msAtPointer(event.clientX, rect?.left ?? 0, rect?.width ?? 0, timelineMs)
  }

  const holding = useRef(false)
  const handle = {
    onPointerDown(event: PointerEvent<HTMLElement>) {
      event.stopPropagation()
      event.currentTarget.setPointerCapture?.(event.pointerId)
      holding.current = true
    },
    onPointerMove(event: PointerEvent<HTMLElement>) {
      if (holding.current) onSeek(at(event), 'move')
    },
    onPointerUp(event: PointerEvent<HTMLElement>) {
      if (!holding.current) return
      holding.current = false
      onSeek(at(event), 'end')
    },
  }

  return (
    <div className={styles.wrap}>
      <div
        ref={lane}
        dir="ltr"
        className={styles.timeline}
        data-testid="timeline"
        aria-label={t('mix.timeline')}
        onPointerDown={(event) => onSeek(at(event), 'end')}
      >
        {sounds.map((row) => (
          <Tag
            key={row.key}
            row={row}
            timelineMs={timelineMs}
            lane={lane}
            selected={selectedKey === row.key}
            onMove={(ms) => onMove(row.key, ms)}
            onSelect={() => onSelect(row.key)}
          />
        ))}
        <div className={styles.wave}>
          {main ? (
            <div
              className={styles.block}
              style={{
                insetInlineStart: `${(main.startMs / timelineMs) * 100}%`,
                inlineSize: `${Math.min(100, (main.durationMs / timelineMs) * 100)}%`,
              }}
            >
              {mainPeaks ? <Shape peaks={mainPeaks} /> : null}
            </div>
          ) : null}
        </div>
        <div
          className={styles.playhead}
          style={{ insetInlineStart: `${Math.min(100, (positionMs / timelineMs) * 100)}%` }}
        >
          <div className={styles.handle} aria-hidden="true" {...handle} />
        </div>
      </div>
      <p className={styles.hint}>{t('mix.timelineHint')}</p>
    </div>
  )
}
