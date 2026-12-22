import { useEffect, useRef, useState } from 'react'
import { useTranslation } from 'react-i18next'
import WaveSurfer from 'wavesurfer.js'
import RegionsPlugin, { type Region } from 'wavesurfer.js/dist/plugins/regions.esm.js'
import { Button } from '../../../shared/ui/Button'
import styles from './EditorWave.module.css'

type Props = {
  blob: Blob
  /** The trim tool: when on, a draggable region shows the part that is kept. */
  trim: { enabled: boolean; startMs: number; endMs: number }
  onTrim: (startMs: number, endMs: number) => void
  /** Preview only: the speed and a volume cut. The saved result always comes from the server. */
  rate: number
  gain: number
  /** Where the playhead stands on the original clip, for the preview. */
  onTime?: (ms: number) => void
}

const REGION_COLOR = 'rgba(255, 58, 32, 0.2)'

/** The waveform with play, and the trim region to drag. Time runs left to right, even on the Arabic page. */
export function EditorWave({ blob, trim, onTrim, rate, gain, onTime }: Props) {
  const { t } = useTranslation()
  const container = useRef<HTMLDivElement>(null)
  const wave = useRef<WaveSurfer | null>(null)
  const region = useRef<Region | null>(null)
  const regions = useRef<ReturnType<typeof RegionsPlugin.create> | null>(null)
  const latest = useRef({ trim, onTrim, onTime })
  latest.current = { trim, onTrim, onTime }
  const [ready, setReady] = useState(false)
  const [playing, setPlaying] = useState(false)

  useEffect(() => {
    if (!container.current) return
    const plugin = RegionsPlugin.create()
    const ws = WaveSurfer.create({
      container: container.current,
      height: 96,
      waveColor: '#8fb0aa',
      progressColor: '#cedfd9',
      cursorColor: '#ff3a20',
      cursorWidth: 2,
      barWidth: 2,
      barGap: 2,
      barRadius: 2,
      normalize: true,
      url: URL.createObjectURL(blob),
      plugins: [plugin],
    })
    wave.current = ws
    regions.current = plugin
    ws.on('ready', () => setReady(true))
    ws.on('timeupdate', (seconds) => latest.current.onTime?.(Math.round(seconds * 1000)))
    ws.on('play', () => setPlaying(true))
    ws.on('pause', () => setPlaying(false))
    plugin.on('region-updated', (updated) => {
      latest.current.onTrim(Math.round(updated.start * 1000), Math.round(updated.end * 1000))
    })
    return () => {
      const media = ws.getMediaElement()
      ws.destroy()
      if (media) URL.revokeObjectURL(media.src)
      wave.current = null
      region.current = null
      regions.current = null
      setReady(false)
      setPlaying(false)
    }
  }, [blob])

  // The trim region follows the tool: on or off, and the numbers typed in the fields.
  useEffect(() => {
    const plugin = regions.current
    if (!ready || !plugin) return
    if (!trim.enabled) {
      region.current?.remove()
      region.current = null
      return
    }
    const start = trim.startMs / 1000
    const end = trim.endMs / 1000
    if (!region.current) {
      region.current = plugin.addRegion({ start, end, color: REGION_COLOR, drag: true, resize: true })
    } else if (Math.abs(region.current.start - start) > 0.002 || Math.abs(region.current.end - end) > 0.002) {
      region.current.setOptions({ start, end })
    }
  }, [ready, trim.enabled, trim.startMs, trim.endMs])

  useEffect(() => {
    wave.current?.setPlaybackRate(rate, true)
  }, [rate, ready])

  useEffect(() => {
    wave.current?.setVolume(gain)
  }, [gain, ready])

  function toggle() {
    const ws = wave.current
    if (!ws) return
    if (ws.isPlaying()) {
      ws.pause()
    } else if (trim.enabled && region.current) {
      region.current.play()
    } else {
      void ws.play()
    }
  }

  return (
    <div className={styles.wrap}>
      <div ref={container} className={styles.wave} dir="ltr" aria-hidden="true" />
      {!ready ? <p className={styles.loading}>{t('editor.drawing')}</p> : null}
      <div className={styles.controls}>
        <Button variant="secondary" onClick={toggle} disabled={!ready}>
          {playing ? t('editor.pause') : trim.enabled ? t('editor.playSelection') : t('editor.play')}
        </Button>
        <p className={styles.note}>{t('editor.previewNote')}</p>
      </div>
    </div>
  )
}
