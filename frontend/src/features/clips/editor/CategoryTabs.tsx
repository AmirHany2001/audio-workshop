import { useEffect, useLayoutEffect, useRef, useState, type KeyboardEvent } from 'react'
import styles from './CategoryTabs.module.css'

type Props = {
  tabs: { id: string; label: string }[]
  value: string
  /** True when the page reads right to left: the arrow keys and the flying-in side are mirrored. */
  rtl: boolean
  label: string
  onChange: (id: string) => void
}

/* The numbers the author chose by eye: 3.5 waves across, a 14px rail, a ripple of 3, a speed of 3. */
const WAVES = 3.5
const RAIL = 14
const RIPPLE = 3
const SPEED = 3

function wavePath(phase: number): string {
  const steps = 60
  let d = ''
  for (let i = 0; i <= steps; i++) {
    const x = (i / steps) * 100
    const y = RAIL / 2 + RIPPLE * Math.sin((i / steps) * WAVES * 2 * Math.PI - phase)
    d += `${i === 0 ? 'M' : 'L'}${x.toFixed(2)} ${y.toFixed(2)}`
  }
  return d
}

const calm = () => window.matchMedia?.('(prefers-reduced-motion: reduce)').matches ?? false

/**
 * Category names as floating text with a thin scarlet wave under them. The wave glides to the chosen name and keeps
 * rippling (by the clock, so the speed is the same on every screen); with reduced motion it is still and only jumps.
 */
export function CategoryTabs({ tabs, value, rtl, label, onChange }: Props) {
  const strip = useRef<HTMLDivElement>(null)
  const buttons = useRef(new Map<string, HTMLButtonElement>())
  const path = useRef<SVGPathElement>(null)
  const [rail, setRail] = useState({ left: 0, width: 0 })

  function measure() {
    const el = buttons.current.get(value)
    if (el) setRail({ left: el.offsetLeft, width: el.offsetWidth })
  }
  useLayoutEffect(measure, [value, tabs.length])
  useEffect(() => {
    window.addEventListener('resize', measure)
    return () => window.removeEventListener('resize', measure)
  })

  useEffect(() => {
    const el = path.current
    if (!el) return
    el.setAttribute('d', wavePath(0))
    if (calm()) return
    let frame = 0
    const started = performance.now()
    const tick = (now: number) => {
      el.setAttribute('d', wavePath(((now - started) / 1000) * SPEED))
      frame = requestAnimationFrame(tick)
    }
    frame = requestAnimationFrame(tick)
    return () => cancelAnimationFrame(frame)
  }, [])

  function key(event: KeyboardEvent<HTMLButtonElement>) {
    const forward = event.key === (rtl ? 'ArrowLeft' : 'ArrowRight')
    const backward = event.key === (rtl ? 'ArrowRight' : 'ArrowLeft')
    if (!forward && !backward) return
    event.preventDefault()
    const at = tabs.findIndex((tab) => tab.id === value)
    const next = tabs[(at + (forward ? 1 : tabs.length - 1)) % tabs.length]!
    onChange(next.id)
    buttons.current.get(next.id)?.focus()
  }

  return (
    <div ref={strip} className={styles.strip} role="tablist" aria-label={label}>
      {tabs.map((tab) => (
        <button
          key={tab.id}
          ref={(el) => {
            if (el) buttons.current.set(tab.id, el)
            else buttons.current.delete(tab.id)
          }}
          type="button"
          role="tab"
          id={`edit-tab-${tab.id}`}
          aria-selected={tab.id === value}
          aria-controls="edit-tools"
          tabIndex={tab.id === value ? 0 : -1}
          className={styles.tab}
          onClick={() => onChange(tab.id)}
          onKeyDown={key}
        >
          {tab.label}
        </button>
      ))}
      <svg
        className={styles.rail}
        style={{ left: rail.left, width: rail.width }}
        viewBox={`0 0 100 ${RAIL}`}
        preserveAspectRatio="none"
        aria-hidden="true"
      >
        <path ref={path} />
      </svg>
    </div>
  )
}
