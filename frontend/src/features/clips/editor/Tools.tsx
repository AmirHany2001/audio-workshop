import { useEffect, useId, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { LinkButton, buttonClass } from '../../../shared/ui/Button'
import { CategoryTabs } from './CategoryTabs'
import {
  CATEGORIES,
  ECHO_DECAY,
  ECHO_DELAY,
  ECHO_PRESETS,
  EQ_BANDS_HZ,
  EQ_DB,
  EQ_GROUPS,
  LOOP,
  PITCH,
  SPEED,
  STRENGTHS,
  VOLUME,
  chain,
  groupGain,
  withGroupGain,
  withTool,
  type Draft,
  type EchoPreset,
  type EqGroup,
  type ToolId,
} from './editModel'
import styles from './Tools.module.css'

type Props = {
  clipId: string
  canMix: boolean
  /** How long the result will be, to say where the fades are. */
  resultMs: number
  draft: Draft
  onChange: (next: Draft) => void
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

/** A labelled range slider. Numbers always run left to right. */
function Slider({
  label,
  range,
  value,
  onChange,
}: {
  label: string
  range: { min: number; max: number; step: number }
  value: number
  onChange: (value: number) => void
}) {
  const id = useId()
  return (
    <div className={styles.field}>
      <label htmlFor={id}>{label}</label>
      <input
        id={id}
        type="range"
        dir="ltr"
        min={range.min}
        max={range.max}
        step={range.step}
        value={value}
        onChange={(e) => onChange(Number(e.target.value))}
      />
    </div>
  )
}

const signed = (db: number) => `${db > 0 ? '+' : ''}${db}`
const seconds = (ms: number) => Number((ms / 1000).toFixed(1))

export function Tools({ clipId, canMix, resultMs, draft, onChange }: Props) {
  const { t, i18n } = useTranslation()
  const rtl = i18n.dir() === 'rtl'
  const [category, setCategory] = useState<string>(CATEGORIES[0]!.id)
  const [selected, setSelected] = useState<ToolId | null>(null)
  // Which way the tools fly in: from the side the wave is travelling to. Mirrored when the page is mirrored.
  const [forward, setForward] = useState(true)
  const set = <K extends ToolId>(key: K, value: Partial<Draft[K]>) =>
    onChange({ ...draft, [key]: { ...draft[key], ...value } })
  const [allBands, setAllBands] = useState(false)

  const current = CATEGORIES.find((c) => c.id === category) ?? CATEGORIES[0]!
  const fly = (forward ? 55 : -55) * (rtl ? -1 : 1)

  function changeCategory(id: string) {
    setForward(CATEGORIES.findIndex((c) => c.id === id) >= CATEGORIES.findIndex((c) => c.id === category))
    setCategory(id)
  }

  function pick(id: ToolId) {
    if (!draft[id].enabled) onChange(withTool(draft, id, true))
    setSelected(id)
  }

  function remove(id: ToolId) {
    onChange(withTool(draft, id, false))
    if (selected === id) setSelected(null)
  }

  const chosen = chain(draft)
  // The numbers of a tool are shown only inside its own category: leaving it hides them.
  const shown = selected && current.tools.includes(selected) ? selected : null

  /** From a chip: go to the tool's category and show its numbers. */
  function edit(id: ToolId) {
    const home = CATEGORIES.find((c) => c.tools.includes(id))
    if (home) changeCategory(home.id)
    setSelected(id)
  }

  return (
    <section className={styles.tools} aria-label={t('editor.tools')}>
      <CategoryTabs
        tabs={CATEGORIES.map((c) => ({ id: c.id, label: t(`editor.category.${c.id}`) }))}
        value={current.id}
        rtl={rtl}
        label={t('editor.categories')}
        onChange={changeCategory}
      />

      <div
        id="edit-tools"
        role="tabpanel"
        aria-labelledby={`edit-tab-${current.id}`}
        className={styles.panel}
        key={current.id}
        style={{ '--fly': `${fly}px` } as React.CSSProperties}
      >
        {current.tools.length > 0 ? (
          <ul className={styles.list}>
            {current.tools.map((id, index) => (
              <li key={id} style={{ animationDelay: `${index * 80}ms` }} className={styles.item}>
                <button
                  type="button"
                  aria-pressed={draft[id].enabled}
                  className={`${styles.toolName} ${selected === id ? styles.chosen : ''}`}
                  onClick={() => pick(id)}
                >
                  {t(`editor.${id}.title`)}
                </button>
              </li>
            ))}
          </ul>
        ) : (
          <div className={styles.soundsNote}>
            <p>{t('editor.sounds.hint')}</p>
            {canMix ? (
              <LinkButton to={`/mix?clips=${clipId}`} variant="secondary">
                {t('editor.sounds.open')}
              </LinkButton>
            ) : (
              <p>{t('editor.sounds.notReady')}</p>
            )}
          </div>
        )}
      </div>

      {shown ? (
        <div className={styles.detail} data-testid="tool-detail">
          <p className={styles.hint}>{t(`editor.${shown}.hint`)}</p>
          {shown === 'trim' ? (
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
          ) : null}
          {shown === 'speed' ? (
            <Slider
              label={t('editor.speed.value', { value: draft.speed.factor.toFixed(2) })}
              range={SPEED}
              value={draft.speed.factor}
              onChange={(factor) => set('speed', { factor })}
            />
          ) : null}
          {shown === 'pitch' ? (
            <Slider
              label={t('editor.pitch.value', { value: signed(draft.pitch.semitones) })}
              range={PITCH}
              value={draft.pitch.semitones}
              onChange={(semitones) => set('pitch', { semitones })}
            />
          ) : null}
          {shown === 'loop' ? (
            <Slider
              label={t('editor.loop.value', { value: draft.loop.times })}
              range={LOOP}
              value={draft.loop.times}
              onChange={(times) => set('loop', { times })}
            />
          ) : null}
          {shown === 'denoise' || shown === 'gate' || shown === 'compressor' || shown === 'chorus' ? (
            <div className={styles.presets} role="group" aria-label={t('editor.strength.label')}>
              {STRENGTHS.map((level) => (
                <button
                  key={level}
                  type="button"
                  className={styles.preset}
                  aria-pressed={draft[shown].level === level}
                  onClick={() => set(shown, { level })}
                >
                  {t(`editor.strength.${level}`)}
                </button>
              ))}
            </div>
          ) : null}
          {shown === 'eq' ? (
            <>
              {(Object.keys(EQ_GROUPS) as EqGroup[]).map((group) => (
                <Slider
                  key={group}
                  label={t(`editor.eq.${group}`, { value: signed(groupGain(draft.eq.gains, group)) })}
                  range={EQ_DB}
                  value={groupGain(draft.eq.gains, group)}
                  onChange={(db) => set('eq', { gains: withGroupGain(draft.eq.gains, group, db) })}
                />
              ))}
              <button
                type="button"
                className={buttonClass('ghost', styles.expand, true)}
                aria-expanded={allBands}
                onClick={() => setAllBands(!allBands)}
              >
                {t('editor.eq.advanced')}
                <span aria-hidden="true">{allBands ? '▴' : '▾'}</span>
              </button>
              {allBands
                ? EQ_BANDS_HZ.map((hz, i) => (
                    <Slider
                      key={hz}
                      label={t('editor.eq.band', { hz, value: signed(draft.eq.gains[i]!) })}
                      range={EQ_DB}
                      value={draft.eq.gains[i]!}
                      onChange={(db) =>
                        set('eq', { gains: draft.eq.gains.map((g, at) => (at === i ? db : g)) })
                      }
                    />
                  ))
                : null}
            </>
          ) : null}
          {shown === 'echo' ? (
            <>
              <div className={styles.presets} role="group" aria-label={t('editor.echo.presets')}>
                {(Object.keys(ECHO_PRESETS) as EchoPreset[]).map((name) => (
                  <button
                    key={name}
                    type="button"
                    className={styles.preset}
                    aria-pressed={
                      draft.echo.delayMs === ECHO_PRESETS[name].delayMs &&
                      draft.echo.decay === ECHO_PRESETS[name].decay
                    }
                    onClick={() => set('echo', ECHO_PRESETS[name])}
                  >
                    {t(`editor.echo.${name}`)}
                  </button>
                ))}
              </div>
              <Slider
                label={t('editor.echo.delay', { value: draft.echo.delayMs / 1000 })}
                range={ECHO_DELAY}
                value={draft.echo.delayMs}
                onChange={(delayMs) => set('echo', { delayMs })}
              />
              <Slider
                label={t('editor.echo.decay', { value: Math.round(draft.echo.decay * 100) })}
                range={ECHO_DECAY}
                value={draft.echo.decay}
                onChange={(decay) => set('echo', { decay: Math.round(decay * 100) / 100 })}
              />
            </>
          ) : null}
          {shown === 'fade' ? (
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
          ) : null}
          {shown === 'fade' && draft.fade.inMs + draft.fade.outMs <= resultMs ? (
            <p className={styles.hint} data-testid="fade-explain">
              {draft.fade.inMs > 0 ? `${t('editor.fade.explainIn', { to: seconds(draft.fade.inMs) })} ` : ''}
              {draft.fade.outMs > 0
                ? t('editor.fade.explainOut', {
                    from: seconds(resultMs - draft.fade.outMs),
                    to: seconds(resultMs),
                  })
                : ''}
            </p>
          ) : null}
          {shown === 'volume' ? (
            <Slider
              label={t('editor.volume.value', { value: signed(draft.volume.db) })}
              range={VOLUME}
              value={draft.volume.db}
              onChange={(db) => set('volume', { db })}
            />
          ) : null}
        </div>
      ) : null}

      <div className={styles.chain}>
        <h2 className={styles.chainTitle}>{t('editor.chain.title')}</h2>
        {chosen.length === 0 ? (
          <p className={styles.hint}>{t('editor.chain.empty')}</p>
        ) : (
          <ol className={styles.chips}>
            {chosen.map((id) => (
              <li key={id} className={`${styles.chip} ${selected === id ? styles.chipOn : ''}`}>
                <button
                  type="button"
                  aria-label={t('editor.chain.edit', { tool: t(`editor.${id}.title`) })}
                  onClick={() => edit(id)}
                >
                  {t(`editor.${id}.title`)}
                </button>
                <button
                  type="button"
                  aria-label={t('editor.chain.remove', { tool: t(`editor.${id}.title`) })}
                  onClick={() => remove(id)}
                >
                  ✕
                </button>
              </li>
            ))}
          </ol>
        )}
        {chosen.length > 1 ? <p className={styles.hint}>{t('editor.chain.fixed')}</p> : null}
      </div>
    </section>
  )
}
