import type { CSSProperties } from 'react'
import styles from './Waveform.module.css'

interface Props {
  bars?: number
  /** The bars from `highlightFrom` to `highlightTo` use the mint colour, the rest Pine Blue. */
  highlightFrom?: number
  highlightTo?: number
  className?: string
}

/** The height of bar i, 0.25 to 1. Fixed numbers (no randomness), so the picture is the same on every render. */
export function barHeight(index: number): number {
  return 0.25 + 0.75 * Math.abs(Math.sin(index * 0.55) * Math.cos(index * 0.21))
}

/** A decorative, animated waveform. Hidden from screen readers. */
export function Waveform({ bars = 56, highlightFrom = 24, highlightTo = 31, className }: Props) {
  return (
    <div className={`${styles.wave} ${className ?? ''}`} aria-hidden="true" data-testid="waveform">
      {Array.from({ length: bars }, (_, i) => {
        const style = {
          '--h': barHeight(i).toFixed(2),
          animationDelay: `${(i * 0.06).toFixed(2)}s`,
        } as CSSProperties
        const lit = i >= highlightFrom && i <= highlightTo
        return <i key={i} className={lit ? styles.lit : undefined} style={style} />
      })}
    </div>
  )
}
