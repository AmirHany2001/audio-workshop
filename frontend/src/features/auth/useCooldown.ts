import { useCallback, useEffect, useState } from 'react'

/** Counts down seconds (after a 429 "too many attempts") so the button comes back by itself. */
export function useCooldown() {
  const [seconds, setSeconds] = useState(0)
  useEffect(() => {
    if (seconds <= 0) return
    const timer = window.setTimeout(() => setSeconds((s) => s - 1), 1000)
    return () => window.clearTimeout(timer)
  }, [seconds])
  const start = useCallback((value: number) => setSeconds(Math.ceil(value)), [])
  return { seconds, start }
}
