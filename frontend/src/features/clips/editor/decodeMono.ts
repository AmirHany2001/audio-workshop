/** Turns an audio file into samples. The only part of the preview that needs the browser's audio, so tests replace it. */
export const PREVIEW_RATE = 22050

export async function decodeMono(blob: Blob): Promise<{ samples: Float32Array; sampleRate: number }> {
  const context = new AudioContext({ sampleRate: PREVIEW_RATE })
  try {
    const buffer = await context.decodeAudioData(await blob.arrayBuffer())
    const samples = new Float32Array(buffer.length)
    for (let channel = 0; channel < buffer.numberOfChannels; channel++) {
      const data = buffer.getChannelData(channel)
      for (let i = 0; i < samples.length; i++) samples[i]! += data[i]! / buffer.numberOfChannels
    }
    return { samples, sampleRate: buffer.sampleRate }
  } finally {
    void context.close()
  }
}
