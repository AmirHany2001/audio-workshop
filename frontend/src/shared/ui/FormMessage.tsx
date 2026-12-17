import type { ReactNode } from 'react'
import styles from './Fields.module.css'

/** A message about the whole form. An error always has an icon and text, never colour alone. */
export function FormMessage({ kind, children }: { kind: 'error' | 'info'; children: ReactNode }) {
  return (
    <div
      className={`${styles.message} ${kind === 'error' ? styles.messageError : styles.messageInfo}`}
      role={kind === 'error' ? 'alert' : 'status'}
    >
      <span aria-hidden="true">{kind === 'error' ? '⚠' : 'ℹ'}</span>
      <div>{children}</div>
    </div>
  )
}
