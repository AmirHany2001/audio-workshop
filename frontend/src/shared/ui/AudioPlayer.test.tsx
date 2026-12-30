import { fireEvent, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it, vi } from 'vitest'
import '../i18n'
import { AudioPlayer } from './AudioPlayer'

describe('the audio player', () => {
  it('plays, pauses, shows the time and moves the position', async () => {
    render(<AudioPlayer src="blob:a" label="Song" />)
    const audio = screen.getByLabelText<HTMLAudioElement>('Song', { selector: 'audio' })
    const play = vi.spyOn(audio, 'play').mockResolvedValue()
    const pause = vi.spyOn(audio, 'pause').mockImplementation(() => {})
    const user = userEvent.setup()

    await user.click(screen.getByRole('button', { name: 'Play' }))
    expect(play).toHaveBeenCalled()
    fireEvent.play(audio)
    await user.click(screen.getByRole('button', { name: 'Pause' }))
    expect(pause).toHaveBeenCalled()

    Object.defineProperty(audio, 'duration', { value: 26, configurable: true })
    fireEvent.loadedMetadata(audio)
    fireEvent.change(screen.getByRole('slider', { name: 'Position' }), { target: { value: '18' } })

    expect(screen.getByText('0:18 / 0:26')).toBeInTheDocument()
    expect(audio.currentTime).toBe(18)
  })
})
