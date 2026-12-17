import { motion, useReducedMotion } from 'motion/react'
import type { ReactNode } from 'react'

interface Props {
  children: ReactNode
  /** Position in a group: each next item starts a little later (the staggered look). */
  index?: number
  className?: string
}

/** Fades and rises into view once, when it first scrolls onto the screen. Plain when the person asks for less motion. */
export function Reveal({ children, index = 0, className }: Props) {
  const reduced = useReducedMotion()
  if (reduced) {
    return <div className={className}>{children}</div>
  }
  return (
    <motion.div
      className={className}
      initial={{ opacity: 0, y: 24 }}
      whileInView={{ opacity: 1, y: 0 }}
      viewport={{ once: true, margin: '0px 0px -60px 0px' }}
      transition={{ duration: 0.55, delay: index * 0.08, ease: 'easeOut' }}
    >
      {children}
    </motion.div>
  )
}
