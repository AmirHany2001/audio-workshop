import styles from './Shape.module.css'

/** The picture of a sound: one thin line for the loudest sample of each part. */
export function Shape({ peaks }: { peaks: number[] }) {
  const d = peaks
    .map((p, i) => {
      const half = Math.max(0.04, p) * 20
      return `M${i + 0.5} ${20 - half}V${20 + half}`
    })
    .join('')
  return (
    <svg
      viewBox={`0 0 ${peaks.length} 40`}
      preserveAspectRatio="none"
      className={styles.shape}
      aria-hidden="true"
    >
      <path d={d} />
    </svg>
  )
}
