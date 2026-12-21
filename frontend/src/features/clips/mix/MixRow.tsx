import { useEffect, useRef, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { MAX_GAIN, NUDGE_MS, parseSeconds, secondsText, shifted, type Row } from './mixModel'
import { Shape } from './Shape'
import { useBlockDrag } from './useBlockDrag'
import styles from './MixRow.module.css'

type Props = {
  row: Row
  index: number
  timelineMs: number
  peaks: number[] | null
  heard: boolean
  selected: boolean
  onChange: (patch: Partial<Row>) => void
  onRepeat: () => void
  onRemove: () => void
}

/**
 * One row: its name, mute and solo, its level, WHEN it starts, and its place on the shared timeline. The start has
 * a number in seconds with an "earlier" and a "later" button: they move this row in time, they do not reorder
 * anything (everything in a mix plays together).
 */
export function MixRow({
  row,
  index,
  timelineMs,
  peaks,
  heard,
  selected,
  onChange,
  onRepeat,
  onRemove,
}: Props) {
  const { t } = useTranslation()
  const [startText, setStartText] = useState(secondsText(row.startMs))
  // The number follows the row when the buttons (or a new start from the playhead) change it.
  useEffect(() => setStartText(secondsText(row.startMs)), [row.startMs])
  const lane = useRef<HTMLDivElement>(null)
  const drag = useBlockDrag({
    startMs: row.startMs,
    durationMs: row.durationMs,
    timelineMs,
    lane,
    onMove: (startMs) => onChange({ startMs }),
  })
  const percent = Math.round(row.gain * 100)
  const left = (row.startMs / timelineMs) * 100
  const width = Math.min(100 - left, (row.durationMs / timelineMs) * 100)

  return (
    <li
      id={`mix-row-${row.key}`}
      className={`${styles.row} ${heard ? '' : styles.silent} ${selected ? styles.picked : ''}`}
      aria-label={row.name}
    >
      <div className={styles.head}>
        <span className={styles.name} dir="auto">
          <span className={styles.kind}>{row.kind === 'sound' ? t('mix.kindSound') : t('mix.kindClip')}</span>
          {row.name}
        </span>
        <span className={styles.buttons}>
          <button
            type="button"
            aria-pressed={row.muted}
            aria-label={t('mix.mute', { title: row.name })}
            title={t('mix.muteHelp')}
            className={row.muted ? styles.on : ''}
            onClick={() => onChange({ muted: !row.muted })}
          >
            M
          </button>
          <button
            type="button"
            aria-pressed={row.solo}
            aria-label={t('mix.solo', { title: row.name })}
            title={t('mix.soloHelp')}
            className={row.solo ? styles.on : ''}
            onClick={() => onChange({ solo: !row.solo })}
          >
            S
          </button>
          <button type="button" aria-label={t('mix.repeat', { title: row.name })} onClick={onRepeat}>
            ⧉
          </button>
          <button type="button" aria-label={t('mix.remove', { title: row.name })} onClick={onRemove}>
            ✕
          </button>
        </span>
      </div>

      <div className={styles.controls}>
        <label className={styles.level}>
          <span>
            {t('mix.level')}: <output>{percent}%</output>
          </span>
          <input
            type="range"
            min={0}
            max={MAX_GAIN * 100}
            step={1}
            value={percent}
            aria-label={t('mix.levelOf', { title: row.name })}
            onChange={(event) => onChange({ gain: Number(event.target.value) / 100 })}
          />
        </label>

        <div className={styles.start} role="group" aria-label={t('mix.startOf', { title: row.name })}>
          <span className={styles.startLabel}>{t('mix.starts')}</span>
          <button
            type="button"
            aria-label={t('mix.earlier', { title: row.name })}
            disabled={row.startMs === 0}
            onClick={() => onChange({ startMs: shifted(row.startMs, -NUDGE_MS) })}
          >
            {t('mix.earlierShort')}
          </button>
          <input
            inputMode="decimal"
            aria-label={t('mix.startSeconds', { title: row.name })}
            value={startText}
            onChange={(event) => setStartText(event.target.value)}
            onBlur={() => {
              const ms = parseSeconds(startText)
              if (ms === null) setStartText(secondsText(row.startMs))
              else onChange({ startMs: ms })
            }}
            onKeyDown={(event) => {
              if (event.key === 'Enter') event.currentTarget.blur()
            }}
          />
          <span aria-hidden="true">{t('mix.secondsShort')}</span>
          <button
            type="button"
            aria-label={t('mix.later', { title: row.name })}
            onClick={() => onChange({ startMs: shifted(row.startMs, NUDGE_MS) })}
          >
            {t('mix.laterShort')}
          </button>
        </div>
      </div>

      <div ref={lane} className={styles.lane} dir="ltr" data-testid={`lane-${index}`}>
        <div
          className={styles.block}
          style={{ insetInlineStart: `${left}%`, inlineSize: `${width}%` }}
          title={t('mix.dragHelp')}
          {...drag}
        >
          {peaks ? <Shape peaks={peaks} /> : <span className={styles.loading}>{t('mix.loadingRow')}</span>}
        </div>
      </div>
    </li>
  )
}
