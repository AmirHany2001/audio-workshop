import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { describe, expect, it, vi } from 'vitest'
import { server } from '../test/server'
import { Providers } from './Providers'
import { routes } from './routes'

// The test's own URL constant hides the browser's URL, so the browser's is kept under another name.
const URL_ = globalThis.URL
const URL = 'http://localhost/api/v1'
const item = { id: 'v1', chars: 5, voice: 'IAPETUS', clipId: null, createdAt: '2026-12-30T10:00:00Z' }

function open(over: Record<string, unknown> = {}) {
  server.use(
    http.post(`${URL}/auth/refresh`, () =>
      HttpResponse.json({ accessToken: 'a', tokenType: 'Bearer', expiresIn: 900 }),
    ),
    http.get(`${URL}/voiceovers`, () =>
      HttpResponse.json({
        available: true,
        remainingChars: 20,
        maxChars: 10000,
        previewsLeft: 5,
        items: [],
        ...over,
      }),
    ),
  )
  render(
    <Providers>
      <RouterProvider router={createMemoryRouter(routes, { initialEntries: ['/voiceover'] })} />
    </Providers>,
  )
}

describe('voiceover', () => {
  it('sends the text with the chosen voice and says where it will be read', async () => {
    let asked: unknown
    server.use(
      http.post(`${URL}/voiceovers`, async ({ request }) => {
        asked = await request.json()
        return HttpResponse.json({ ...item, state: 'QUEUED', errorCode: null }, { status: 202 })
      }),
    )
    open()
    const user = userEvent.setup()

    await user.type(await screen.findByRole('textbox', { name: 'Your text' }), 'أهلا')
    expect(screen.getByText(/sent to Google/)).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Achird' }))
    await user.click(screen.getByRole('button', { name: 'Make the voiceover' }))

    await vi.waitFor(() => expect(asked).toEqual({ text: 'أهلا', voice: 'ACHIRD' }))
  })

  it('plays a sample of the chosen voice and does not ask for it twice', async () => {
    let asked = 0
    URL_.createObjectURL = () => 'blob:sample'
    URL_.revokeObjectURL = () => {}
    server.use(
      http.post(`${URL}/voiceovers/preview`, () => {
        asked++
        return new HttpResponse(new Uint8Array([1, 2, 3]), {
          headers: { 'Content-Type': 'audio/wav' },
        })
      }),
    )
    open()
    const user = userEvent.setup()

    await user.type(await screen.findByRole('textbox', { name: 'Your text' }), 'أهلا')
    await user.click(screen.getByRole('button', { name: 'Hear a sample' }))

    expect(await screen.findByLabelText('Hear a sample', { selector: 'audio' })).toHaveAttribute(
      'src',
      'blob:sample',
    )
    expect(screen.getByRole('button', { name: 'Hear a sample' })).toBeDisabled()
    expect(asked).toBe(1)
  })

  it('does not let a text pass what is left for today', async () => {
    open()
    const user = userEvent.setup()

    await user.type(await screen.findByRole('textbox', { name: 'Your text' }), 'a'.repeat(21))

    expect(screen.getByRole('button', { name: 'Make the voiceover' })).toBeDisabled()
    expect(screen.getByText(/21 of 10000 characters. Left for today: 20/)).toBeInTheDocument()
  })

  it('says why the last one failed', async () => {
    open({ items: [{ ...item, state: 'FAILED', errorCode: 'SERVICE_LIMIT' }] })

    expect(await screen.findByText(/reached its limit/)).toBeInTheDocument()
  })
})
