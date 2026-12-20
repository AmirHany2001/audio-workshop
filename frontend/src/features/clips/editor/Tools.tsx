import { useEffect, useId, useState, type ReactNode } from 'react'
import { useTranslation } from 'react-i18next'
import { SPEED, VOLUME, type Draft } from './editModel'
import styles from './Tools.module.css'

type Props = {
  draft: Draft
  onChange: (next: Draft) => void
}

function Tool({
  title,
  hint,
  enabled,
  onToggle,
  children,
}: {
  title: string
  hint: string
  enabled: boolean
  onToggle: (on: boolean) => void
  children?: ReactNode
}) {
  const id = useId()
  return (
    <fieldset className={`${styles.tool} ${enabled ? styles.on : ''}`}>
      <legend className={styles.legend}>
        <label htmlFor={id} className={styles.switch}>
          <input
            id={id}
            type="checkbox"
            role="switch"
            checked={enabled}
            onChange={(e) => onToggle(e.target.checked)}
          />
          <span className={styles.title}>{title}</span>
        </label>
      </legend>
      <p className={styles.hint}>{hint}</p>
      {enabled && children ? <div className={styles.body}>{children}</div> : null}
    </fieldset>
  )
}

/** Seconds with a decimal, kept as milliseconds. The text can be half typed without being overwritten. */
function SecondsField({
  label,
  valueMs,
  onChange,
}: {
  label: string
  valueMs: number
  onChange: (ms: number) => void
}) {
  const id = useId()
  const [text, setText] = useState(String(valueMs / 1000))
  useEffect(() => {
    if (Math.round(parseFloat(text) * 1000) !== valueMs) setText(String(valueMs / 1000))
    // Only an outside change (a drag on the waveform) should rewrite what is typed.
  }, [valueMs])
  return (
    <div className={styles.field}>
      <label htmlFor={id}>{label}</label>
      <input
        id={id}
        type="number"
        inputMode="decimal"
        min={0}
        step={0.1}
        dir="ltr"
        value={text}
        onChange={(e) => {
          setText(e.target.value)
          const seconds = parseFloat(e.target.value)
          if (Number.isFinite(seconds)) onChange(Math.round(seconds * 1000))
        }}
      />
    </div>
  )
}

export function Tools({ draft, onChange }: Props) {
  const { t } = useTranslation()
  const set = <K extends keyof Draft>(key: K, value: Partial<Draft[K]>) =>
    onChange({ ...draft, [key]: { ...draft[key], ...value } })
  const sliderId = useId()
  const volumeId = useId()

  return (
    <div className={styles.tools}>
      <Tool
        title={t('editor.trim.title')}
        hint={t('editor.trim.hint')}
        enabled={draft.trim.enabled}
        onToggle={(on) => set('trim', { enabled: on })}
      >
        <div className={styles.row}>
          <SecondsField
            label={t('editor.trim.start')}
            valueMs={draft.trim.startMs}
            onChange={(ms) => set('trim', { startMs: ms })}
          />
          <SecondsField
            label={t('editor.trim.end')}
            valueMs={draft.trim.endMs}
            onChange={(ms) => set('trim', { endMs: ms })}
          />
        </div>
      </Tool>

      <Tool
        title={t('editor.speed.title')}
        hint={t('editor.speed.hint')}
        enabled={draft.speed.enabled}
        onToggle={(on) => set('speed', { enabled: on })}
      >
        <div className={styles.field}>
          <label htmlFor={sliderId}>
            {t('editor.speed.value', { value: draft.speed.factor.toFixed(2) })}
          </label>
          <input
            id={sliderId}
            type="range"
            dir="ltr"
            min={SPEED.min}
            max={SPEED.max}
            step={SPEED.step}
            value={draft.speed.factor}
            onChange={(e) => set('speed', { factor: Number(e.target.value) })}
          />
        </div>
      </Tool>

      <Tool
        title={t('editor.fade.title')}
        hint={t('editor.fade.hint')}
        enabled={draft.fade.enabled}
        onToggle={(on) => set('fade', { enabled: on })}
      >
        <div className={styles.row}>
          <SecondsField
            label={t('editor.fade.in')}
            valueMs={draft.fade.inMs}
            onChange={(ms) => set('fade', { inMs: ms })}
          />
          <SecondsField
            label={t('editor.fade.out')}
            valueMs={draft.fade.outMs}
            onChange={(ms) => set('fade', { outMs: ms })}
          />
        </div>
      </Tool>

      <Tool
        title={t('editor.volume.title')}
        hint={t('editor.volume.hint')}
        enabled={draft.volume.enabled}
        onToggle={(on) => set('volume', { enabled: on })}
      >
        <div className={styles.field}>
          <label htmlFor={volumeId}>
            {t('editor.volume.value', { value: `${draft.volume.db > 0 ? '+' : ''}${draft.volume.db}` })}
          </label>
          <input
            id={volumeId}
            type="range"
            dir="ltr"
            min={VOLUME.min}
            max={VOLUME.max}
            step={VOLUME.step}
            value={draft.volume.db}
            onChange={(e) => set('volume', { db: Number(e.target.value) })}
          />
        </div>
      </Tool>

      <Tool
        title={t('editor.normalize.title')}
        hint={t('editor.normalize.hint')}
        enabled={draft.normalize.enabled}
        onToggle={(on) => set('normalize', { enabled: on })}
      />
    </div>
  )
}
