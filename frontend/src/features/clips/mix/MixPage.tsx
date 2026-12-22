import { useMutation, useQueryClient } from '@tanstack/react-query'
import { useEffect, useMemo, useRef, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { useNavigate, useSearchParams } from 'react-router'
import { ApiError } from '../../../shared/api/ApiError'
import { formatDuration } from '../../../shared/format'
import { Button, LinkButton } from '../../../shared/ui/Button'
import { FormMessage } from '../../../shared/ui/FormMessage'
import { TextField } from '../../../shared/ui/TextField'
import { clipsApi } from '../clipsApi'
import { CLIPS_KEY, useClips } from '../useClips'
import { mixApi, type Sound } from './mixApi'
import { MixRow } from './MixRow'
import {
  MAX_INPUTS,
  MAX_PREVIEW_MS,
  audible,
  peaksOf,
  problems,
  resultLengthMs,
  toRequest,
  type Row,
} from './mixModel'
import { createMixPlayer, type MixPlayer } from './mixPlayer'
import { SoundPicker } from './SoundPicker'
import { Timeline } from './Timeline'
import styles from './MixPage.module.css'

type Decoded = { buffer: AudioBuffer; peaks: number[] }
const cacheKey = (row: Pick<Row, 'kind' | 'refId'>) => `${row.kind}:${row.refId}`

/**
 * The mix screen: rows of clips and ready-made sounds on one timeline, a preview in the browser, and one button that
 * sends it to the server. A row that is muted (or silent because another row is solo) is neither heard nor sent.
 */
export function MixPage() {
  const { t } = useTranslation()
  const navigate = useNavigate()
  const queryClient = useQueryClient()
  const [params] = useSearchParams()
  const clips = useClips()
  const nextKey = useRef(1)
  const [rows, setRows] = useState<Row[] | null>(null)
  const [title, setTitle] = useState(() => t('mix.defaultTitle'))
  const [decoded, setDecoded] = useState<Map<string, Decoded>>(new Map())
  const [position, setPosition] = useState(0)
  const [playing, setPlaying] = useState(false)
  const [problem, setProblem] = useState<string | null>(null)
  const [selected, setSelected] = useState<number | null>(null)
  const scrubbing = useRef(false)
  const [previewFailed, setPreviewFailed] = useState(false)
  const player = useRef<MixPlayer | null>(null)
  const loading = useRef(new Set<string>())

  // The rows start from the clips named in the address, once the list is known.
  const wanted = (params.get('clips') ?? '').split(',').filter(Boolean)
  const missing = rows !== null ? wanted.filter((id) => !rows.some((r) => r.refId === id)) : []
  useEffect(() => {
    if (rows !== null || !clips.data) return
    const byId = new Map(clips.data.clips.map((c) => [c.id, c]))
    const start: Row[] = []
    for (const id of new Set(wanted)) {
      const clip = byId.get(id)
      if (clip && clip.state === 'DONE' && clip.outputDurationMs)
        start.push({
          key: nextKey.current++,
          kind: 'clip',
          refId: id,
          name: clip.title,
          durationMs: clip.outputDurationMs,
          gain: 1,
          startMs: 0,
          muted: false,
          solo: false,
        })
    }
    setRows(start)
  })

  // One player for the page; the browser's audio is released when the person leaves.
  useEffect(() => {
    try {
      player.current = createMixPlayer()
    } catch {
      setPreviewFailed(true)
    }
    return () => {
      player.current?.close()
      player.current = null
    }
  }, [])

  const list = useMemo(() => rows ?? [], [rows])
  const previewTooLong =
    list.reduce((sum, r) => sum + (r.kind === 'clip' ? r.durationMs : 0), 0) > MAX_PREVIEW_MS

  // Fetch and decode each different clip or sound once (not when the preview would be too big).
  useEffect(() => {
    const current = player.current
    if (!current || previewTooLong) return
    for (const row of list) {
      const key = cacheKey(row)
      if (decoded.has(key) || loading.current.has(key)) continue
      loading.current.add(key)
      const fetchBlob = row.kind === 'clip' ? clipsApi.download(row.refId) : mixApi.soundAudio(row.refId)
      void fetchBlob
        .then((blob) => blob.arrayBuffer())
        .then((data) => current.decode(data))
        .then((buffer) => {
          const peaks = peaksOf(buffer.getChannelData(0), 300)
          setDecoded((previous) => new Map(previous).set(key, { buffer, peaks }))
        })
        .catch(() => setPreviewFailed(true))
        .finally(() => loading.current.delete(key))
    }
  }, [list, decoded, previewTooLong])

  const timelineMs = Math.max(1000, resultLengthMs(list))
  const heardKeys = new Set(audible(list).map((r) => r.key))
  const quota = clips.data?.quota
  const found = problems(list, quota ? quota.clipsMax - quota.clipsUsed : 1)

  function items() {
    return list.flatMap((row) => {
      const d = decoded.get(cacheKey(row))
      return d
        ? [
            {
              key: row.key,
              buffer: d.buffer,
              gain: heardKeys.has(row.key) ? row.gain : 0,
              startMs: row.startMs,
            },
          ]
        : []
    })
  }

  // The playhead follows the player's own clock.
  useEffect(() => {
    if (!playing) return
    let frame = 0
    const tick = () => {
      if (!scrubbing.current) setPosition(player.current?.positionMs() ?? 0)
      frame = requestAnimationFrame(tick)
    }
    frame = requestAnimationFrame(tick)
    return () => cancelAnimationFrame(frame)
  }, [playing])

  // Levels, mute and solo are heard at once while it plays.
  useEffect(() => {
    for (const row of list) player.current?.setGain(row.key, heardKeys.has(row.key) ? row.gain : 0)
  })

  const mainRow = list.reduce<Row | null>(
    (best, r) => (r.kind === 'clip' && (best === null || r.durationMs > best.durationMs) ? r : best),
    null,
  )

  function seek(ms: number, phase: 'move' | 'end') {
    scrubbing.current = phase === 'move'
    setPosition(ms)
    if (phase === 'end' && playing) void play(ms)
  }

  function select(key: number) {
    setSelected(key)
    document.getElementById(`mix-row-${key}`)?.scrollIntoView?.({ block: 'nearest', behavior: 'smooth' })
  }

  async function play(from: number) {
    const started = from >= timelineMs ? 0 : from
    setPosition(started)
    setPlaying(true)
    await player.current?.play(items(), started, () => {
      setPlaying(false)
      setPosition(player.current?.positionMs() ?? 0)
    })
  }

  function stop() {
    player.current?.stop()
    setPlaying(false)
    setPosition(player.current?.positionMs() ?? position)
  }

  // A row that moved in time is heard from its new place without a jump of the playhead.
  const starts = list.map((r) => `${r.key}:${r.startMs}`).join(',')
  const lastStarts = useRef(starts)
  useEffect(() => {
    if (lastStarts.current !== starts && playing) void play(player.current?.positionMs() ?? 0)
    lastStarts.current = starts
  })

  function update(key: number, patch: Partial<Row>) {
    setRows(list.map((r) => (r.key === key ? { ...r, ...patch } : r)))
  }

  function addSound(sound: Sound) {
    if (list.length >= MAX_INPUTS) return
    setRows([
      ...list,
      {
        key: nextKey.current++,
        kind: 'sound',
        refId: sound.id,
        name: sound.name,
        durationMs: sound.durationMs,
        gain: 1,
        startMs: Math.round(position),
        muted: false,
        solo: false,
      },
    ])
  }

  const apply = useMutation({
    mutationFn: () => mixApi.mix(toRequest(list, title.trim())),
    onSuccess: async () => {
      await queryClient.invalidateQueries({ queryKey: CLIPS_KEY })
      void navigate('/clips')
    },
    onError: (error) => setProblem(error instanceof ApiError ? error.message : t('error.generic')),
  })

  if (clips.isPending || rows === null)
    return (
      <main className={styles.page} aria-busy="true">
        <p>{t('mix.loading')}</p>
      </main>
    )

  return (
    <main className={styles.page}>
      <LinkButton to="/clips" variant="ghost" small className={styles.back}>
        ← {t('mix.back')}
      </LinkButton>
      <h1>{t('mix.title')}</h1>
      <p className={styles.note}>{t('mix.intro')}</p>
      {missing.length > 0 ? (
        <FormMessage kind="error">{t('mix.missing', { count: missing.length })}</FormMessage>
      ) : null}
      {previewTooLong ? <FormMessage kind="error">{t('mix.previewTooLong')}</FormMessage> : null}
      {previewFailed && !previewTooLong ? (
        <FormMessage kind="error">{t('mix.previewFailed')}</FormMessage>
      ) : null}

      <div className={styles.transport}>
        {playing ? (
          <Button variant="secondary" onClick={stop}>
            {t('mix.pause')}
          </Button>
        ) : (
          <Button
            variant="secondary"
            disabled={previewTooLong || previewFailed || list.length === 0 || items().length < list.length}
            onClick={() => void play(position)}
          >
            {t('mix.play')}
          </Button>
        )}
        <Button
          variant="ghost"
          onClick={() => {
            stop()
            setPosition(0)
          }}
        >
          {t('mix.toStart')}
        </Button>
        <label className={styles.seek}>
          <span className={styles.time} dir="ltr">
            {formatDuration(position)} / {formatDuration(timelineMs)}
          </span>
          <input
            type="range"
            min={0}
            max={timelineMs}
            step={100}
            value={Math.min(position, timelineMs)}
            aria-label={t('mix.position')}
            onChange={(event) => {
              const to = Number(event.target.value)
              setPosition(to)
              if (playing) void play(to)
            }}
          />
        </label>
      </div>

      <Timeline
        main={mainRow}
        mainPeaks={mainRow ? (decoded.get(cacheKey(mainRow))?.peaks ?? null) : null}
        sounds={list.filter((r) => r.kind === 'sound')}
        timelineMs={timelineMs}
        positionMs={position}
        selectedKey={selected}
        onSeek={seek}
        onMove={(key, startMs) => update(key, { startMs })}
        onSelect={select}
      />

      <ul className={styles.rows}>
        {list.map((row, index) => (
          <MixRow
            key={row.key}
            row={row}
            index={index}
            timelineMs={timelineMs}
            peaks={decoded.get(cacheKey(row))?.peaks ?? null}
            heard={heardKeys.has(row.key)}
            selected={selected === row.key}
            onChange={(patch) => update(row.key, patch)}
            onRepeat={() => {
              if (list.length >= MAX_INPUTS) return
              const at = list.findIndex((r) => r.key === row.key)
              const copy = { ...row, key: nextKey.current++, solo: false }
              setRows([...list.slice(0, at + 1), copy, ...list.slice(at + 1)])
            }}
            onRemove={() => setRows(list.filter((r) => r.key !== row.key))}
          />
        ))}
      </ul>

      <SoundPicker full={list.length >= MAX_INPUTS} positionMs={position} onAdd={addSound} />

      <div className={styles.apply}>
        <TextField
          label={t('mix.name')}
          value={title}
          maxLength={200}
          onChange={(event) => setTitle(event.target.value)}
        />
        <p className={styles.result} role="status">
          {t('mix.result', { length: formatDuration(resultLengthMs(audible(list))) })}
        </p>
        <p className={styles.note}>{t('mix.previewNote')}</p>
        {found.map((code) => (
          <FormMessage key={code} kind="error">
            {t(`mix.problem.${code}`)}
          </FormMessage>
        ))}
        {problem ? <FormMessage kind="error">{problem}</FormMessage> : null}
        <Button
          variant="primary"
          disabled={found.length > 0 || apply.isPending || title.trim() === ''}
          onClick={() => {
            stop()
            setProblem(null)
            apply.mutate()
          }}
        >
          {apply.isPending ? t('auth.working') : t('mix.apply')}
        </Button>
      </div>
    </main>
  )
}
