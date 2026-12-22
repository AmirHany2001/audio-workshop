import { useEffect, useId, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { LinkButton } from '../../../shared/ui/Button'
import { CategoryTabs } from './CategoryTabs'
import { CATEGORIES, SPEED, VOLUME, chain, withTool, type Draft, type ToolId } from './editModel'
import styles from './Tools.module.css'

type Props = {
  clipId: string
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

export function Tools({ clipId, draft, onChange }: Props) {
  const { t, i18n } = useTranslation()
  const rtl = i18n.dir() === 'rtl'
  const [category, setCategory] = useState<string>(CATEGORIES[0]!.id)
  const [selected, setSelected] = useState<ToolId | null>(null)
  // Which way the tools fly in: from the side the wave is travelling to. Mirrored when the page is mirrored.
  const [forward, setForward] = useState(true)
  const set = <K extends ToolId>(key: K, value: Partial<Draft[K]>) =>
    onChange({ ...draft, [key]: { ...draft[key], ...value } })
  const sliderId = useId()
  const volumeId = useId()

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
            <LinkButton to={`/mix?clips=${clipId}`} variant="secondary">
              {t('editor.sounds.open')}
            </LinkButton>
          </div>
        )}
      </div>

      {selected ? (
        <div className={styles.detail}>
          <p className={styles.hint}>{t(`editor.${selected}.hint`)}</p>
          {selected === 'trim' ? (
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
          {selected === 'speed' ? (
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
          ) : null}
          {selected === 'fade' ? (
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
          {selected === 'volume' ? (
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
                  onClick={() => setSelected(id)}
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
