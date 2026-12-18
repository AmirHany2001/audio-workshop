import { describe, expect, it } from 'vitest'
import { pollDelay } from './useClips'
import { validateFile } from './validateFile'

const file = (name: string, size = 100) => new File([new Uint8Array(size)], name)

describe('validateFile', () => {
  it.each(['song.mp3', 'VOICE.WAV', 'clip.mp4', 'memo.m4a'])('accepts %s', (name) => {
    expect(validateFile(file(name))).toBeNull()
  })

  it.each(['notes.txt', 'archive.zip', 'song.mp3.exe', 'noextension', 'image.png'])('refuses %s', (name) => {
    expect(validateFile(file(name))).toBe('upload.unsupported')
  })

  it('refuses an empty file and one over 150 MB', () => {
    expect(validateFile(file('a.mp3', 0))).toBe('upload.empty')
    const big = new File([], 'big.mp3')
    Object.defineProperty(big, 'size', { value: 151 * 1024 * 1024 })
    expect(validateFile(big)).toBe('upload.tooLarge')
  })
})

describe('pollDelay', () => {
  it('starts quick and slows down the longer a clip stays busy', () => {
    expect(pollDelay(0)).toBe(2000)
    expect(pollDelay(10)).toBe(4000)
    expect(pollDelay(25)).toBe(8000)
  })
})
