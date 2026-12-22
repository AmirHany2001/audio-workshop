import { motion, useReducedMotion, useScroll, useTransform } from 'motion/react'
import styles from './ParallaxWaves.module.css'

/**
 * A wave of equal humps from 0 to {@code width}: the first curve, then each next one mirrored ("T"). It repeats every
 * two halves, so sliding it by exactly that distance looks the same as not moving: the drift never jumps.
 */
function wave(half: number, lift: number, width: number): string {
  let d = `M0 100 Q ${half / 2} ${100 - lift} ${half} 100`
  for (let x = half * 2; x <= width; x += half) d += ` T ${x} 100`
  return d
}

/*
 * The screen is 1200 units wide; each wave is one repeat longer, so there is always wave to slide in. These widths and
 * the CSS (element width and slide distance) belong together.
 */
const ONE = { width: 1500, path: wave(150, 80, 1500) } // repeats every 300
const TWO = { width: 1360, path: wave(80, 90, 1360) } // repeats every 160

/**
 * Two soft wave lines behind the page. They drift slowly on their own, in opposite directions, and move at different
 * speeds while the page scrolls. Decorative, and still with reduced motion.
 */
export function ParallaxWaves() {
  const reduced = useReducedMotion()
  const { scrollY } = useScroll()
  const slow = useTransform(scrollY, [0, 1500], [0, -120])
  const fast = useTransform(scrollY, [0, 1500], [0, -320])
  const style = (y: typeof slow) => (reduced ? undefined : { y })
  // The scroll moves the outer box and the drift moves the picture inside: two moves cannot share one element.
  return (
    <div className={styles.layer} aria-hidden="true">
      <motion.div className={styles.one} style={style(slow)}>
        <svg viewBox={`0 0 ${ONE.width} 200`} preserveAspectRatio="none">
          <path d={ONE.path} />
        </svg>
      </motion.div>
      <motion.div className={styles.two} style={style(fast)}>
        <svg viewBox={`0 0 ${TWO.width} 200`} preserveAspectRatio="none">
          <path d={TWO.path} />
        </svg>
      </motion.div>
    </div>
  )
}
