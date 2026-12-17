import { motion, useReducedMotion, useScroll, useTransform } from 'motion/react'
import styles from './ParallaxWaves.module.css'

/** Two soft wave lines behind the page that drift at different speeds while the page scrolls. Decorative. */
export function ParallaxWaves() {
  const reduced = useReducedMotion()
  const { scrollY } = useScroll()
  const slow = useTransform(scrollY, [0, 1500], [0, -120])
  const fast = useTransform(scrollY, [0, 1500], [0, -320])
  const style = (y: typeof slow) => (reduced ? undefined : { y })
  return (
    <div className={styles.layer} aria-hidden="true">
      <motion.svg
        className={styles.one}
        style={style(slow)}
        viewBox="0 0 1200 200"
        preserveAspectRatio="none"
      >
        <path d="M0 100 Q 75 20 150 100 T 300 100 T 450 100 T 600 100 T 750 100 T 900 100 T 1050 100 T 1200 100" />
      </motion.svg>
      <motion.svg
        className={styles.two}
        style={style(fast)}
        viewBox="0 0 1200 200"
        preserveAspectRatio="none"
      >
        <path d="M0 100 Q 40 10 80 100 T 160 100 T 240 100 T 320 100 T 400 100 T 480 100 T 560 100 T 640 100 T 720 100 T 800 100 T 880 100 T 960 100 T 1040 100 T 1120 100 T 1200 100" />
      </motion.svg>
    </div>
  )
}
