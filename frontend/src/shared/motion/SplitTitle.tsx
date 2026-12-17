import styles from './SplitTitle.module.css'

/**
 * The brand word. Two halves slide apart, a scarlet cut line appears between them, then they close again.
 * It stays Latin and left-to-right in Arabic too: it is a name, not a sentence. The halves are hidden from screen
 * readers, which read the label once.
 */
export function SplitTitle({ className }: { className?: string }) {
  return (
    <h1 className={`${styles.title} ${className ?? ''}`} dir="ltr" aria-label="SPLIT">
      <span className={styles.left} aria-hidden="true">
        SP
      </span>
      <span className={styles.cut} aria-hidden="true" />
      <span className={styles.right} aria-hidden="true">
        LIT
      </span>
    </h1>
  )
}
