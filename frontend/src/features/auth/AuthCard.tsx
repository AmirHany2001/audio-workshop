import type { ReactNode } from 'react'
import { Reveal } from '../../shared/motion/Reveal'
import styles from '../../shared/ui/Card.module.css'

export function AuthCard({ title, intro, children }: { title: string; intro?: string; children: ReactNode }) {
  return (
    <main className={styles.page}>
      <Reveal>
        <section className={styles.card}>
          <h1>{title}</h1>
          {intro ? <p className={styles.intro}>{intro}</p> : null}
          {children}
        </section>
      </Reveal>
    </main>
  )
}
