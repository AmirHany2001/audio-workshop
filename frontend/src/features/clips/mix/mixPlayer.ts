/**
 * The preview, on the browser's Web Audio. Everything that touches the audio hardware is here, so the rest of the
 * screen can be tested with a fake player (jsdom has no Web Audio).
 *
 * The preview is decoded at 22.05 kHz, half of the 44.1 kHz of the real result, so a mix of many clips takes half
 * the memory. The finished clip is made by the server at full quality; a soft limiter stands in for the server's.
 */
export const PREVIEW_SAMPLE_RATE = 22050

export type PlayItem = { key: number; buffer: AudioBuffer; gain: number; startMs: number }

export interface MixPlayer {
  decode(data: ArrayBuffer): Promise<AudioBuffer>
  /** Plays from {@code fromMs} on the mix timeline. {@code onEnd} runs when the last sound ends by itself. */
  play(items: PlayItem[], fromMs: number, onEnd: () => void): Promise<void>
  stop(): void
  /** Where the playhead is on the mix timeline (it stays where it stopped). */
  positionMs(): number
  setGain(key: number, gain: number): void
  close(): void
}

export function createMixPlayer(): MixPlayer {
  const ctx = new AudioContext({ sampleRate: PREVIEW_SAMPLE_RATE })
  // Close to a limiter: nothing above about -1 dB, so a loud mix is held instead of crackling.
  const limiter = ctx.createDynamicsCompressor()
  limiter.threshold.value = -1
  limiter.knee.value = 0
  limiter.ratio.value = 20
  limiter.attack.value = 0.003
  limiter.release.value = 0.1
  limiter.connect(ctx.destination)

  let sources: AudioBufferSourceNode[] = []
  const gains = new Map<number, GainNode>()
  let playing = false
  let startedAt = 0
  let fromMs = 0
  let stoppedAt = 0

  const now = () => (playing ? fromMs + (ctx.currentTime - startedAt) * 1000 : stoppedAt)

  function halt() {
    for (const source of sources) {
      source.onended = null
      try {
        source.stop()
      } catch {
        // a source that never started has nothing to stop
      }
      source.disconnect()
    }
    sources = []
    gains.clear()
  }

  return {
    decode: (data) => ctx.decodeAudioData(data),

    async play(items, from, onEnd) {
      halt()
      await ctx.resume()
      startedAt = ctx.currentTime + 0.05
      fromMs = from
      playing = true
      let endMs = 0
      let lastSource: AudioBufferSourceNode | null = null
      for (const item of items) {
        const gain = ctx.createGain()
        gain.gain.value = item.gain
        gain.connect(limiter)
        gains.set(item.key, gain)
        const source = ctx.createBufferSource()
        source.buffer = item.buffer
        source.connect(gain)
        const delaySeconds = (item.startMs - from) / 1000
        const itemEnd = item.startMs + item.buffer.duration * 1000
        if (delaySeconds >= 0) source.start(startedAt + delaySeconds)
        else if (-delaySeconds < item.buffer.duration) source.start(startedAt, -delaySeconds)
        else continue // it ended before the place we start from
        sources.push(source)
        if (itemEnd >= endMs) {
          endMs = itemEnd
          lastSource = source
        }
      }
      if (lastSource) {
        lastSource.onended = () => {
          stoppedAt = Math.min(endMs, now())
          playing = false
          onEnd()
        }
      } else {
        playing = false
        stoppedAt = from
        onEnd()
      }
    },

    stop() {
      stoppedAt = now()
      playing = false
      halt()
    },

    positionMs: now,

    setGain(key, gain) {
      const node = gains.get(key)
      if (node) node.gain.value = gain
    },

    close() {
      halt()
      void ctx.close()
    },
  }
}
