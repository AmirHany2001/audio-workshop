import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { ClipPlayer } from '../../shared/media/ClipPlayer'
import type { Syllable } from './melodyApi'
import styles from './Karaoke.module.css'

/** The player of a melody with its lyrics under it: the syllable being played is lit, so one can sing along. */
export function Karaoke({ clipId, lines }: { clipId: string; lines: Syllable[][] }) {
  const { t } = useTranslation()
  const [now, setNow] = useState<number | null>(null)
  const first = lines[0]?.[0]?.startMs ?? 0
  // Four clicks come before the first word, one beat apart.
  const count = now !== null && now < first ? Math.min(4, Math.floor((now / first) * 4) + 1) : null

  return (
    <>
      <ClipPlayer clipId={clipId} onTime={setNow} />
      <p className={styles.hint}>
        {count === null ? t('melody.singAlong') : t('melody.countIn', { n: count })}
      </p>
      <div className={styles.lines} dir="rtl" lang="ar">
        {lines.map((line, at) => (
          <p key={at} className={styles.line}>
            {words(line).map((word, index) => (
              <span key={index} className={styles.word}>
                {word.map((syllable) => (
                  <span key={syllable.startMs} className={styles[state(syllable, now)]}>
                    {syllable.text}
                  </span>
                ))}
              </span>
            ))}
          </p>
        ))}
      </div>
    </>
  )
}

function state(syllable: Syllable, now: number | null) {
  if (now === null || now < syllable.startMs) return 'ahead'
  return now < syllable.startMs + syllable.durationMs ? 'now' : 'sung'
}

function words(line: Syllable[]) {
  const all: Syllable[][] = [[]]
  for (const syllable of line) {
    all[all.length - 1].push(syllable)
    if (syllable.wordEnd) all.push([])
  }
  return all.filter((word) => word.length > 0)
}
