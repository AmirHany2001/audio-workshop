import { render, screen } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import { barHeight, Waveform } from './Waveform'

describe('Waveform', () => {
  it('draws the requested number of bars and is hidden from screen readers', () => {
    render(<Waveform bars={20} />)
    const wave = screen.getByTestId('waveform')
    expect(wave.children).toHaveLength(20)
    expect(wave).toHaveAttribute('aria-hidden', 'true')
  })

  it('keeps every bar between a quarter and the full height, the same on every render', () => {
    for (let i = 0; i < 200; i++) {
      expect(barHeight(i)).toBeGreaterThanOrEqual(0.25)
      expect(barHeight(i)).toBeLessThanOrEqual(1)
      expect(barHeight(i)).toBe(barHeight(i))
    }
  })
})
