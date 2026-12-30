import { fireEvent, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { describe, expect, it, vi } from 'vitest'
import { server } from '../test/server'
import { Providers } from './Providers'
import { routes } from './routes'

const URL = 'http://localhost/api/v1'
const choices = { mood: 'JOYFUL', speed: 'FAST', style: 'EASTERN', instrument: 'OUD', maqam: 'RAST' }
const item = { id: 'm1', errorCode: null, choices, clipId: 'c1', createdAt: '2026-12-30T10:00:00Z' }

function open(items: unknown[] = []) {
  const asked: unknown[] = []
  server.use(
    http.post(`${URL}/auth/refresh`, () =>
      HttpResponse.json({ accessToken: 'a', tokenType: 'Bearer', expiresIn: 900 }),
    ),
    http.get(`${URL}/melodies`, () =>
      HttpResponse.json({ available: true, remainingToday: 5, maxChars: 1000, items }),
    ),
    http.post(`${URL}/melodies`, async ({ request }) => {
      asked.push(await request.json())
      return HttpResponse.json({ ...item, state: 'QUEUED', clipId: null }, { status: 202 })
    }),
  )
  render(
    <Providers>
      <RouterProvider router={createMemoryRouter(routes, { initialEntries: ['/melody'] })} />
    </Providers>,
  )
  return asked
}

describe('composing a melody', () => {
  it('sends the lyrics with the five choices, AUTO where nothing was picked', async () => {
    const asked = open()
    const user = userEvent.setup()

    await user.type(await screen.findByRole('textbox', { name: 'Your lyrics' }), 'كلمات')
    await user.selectOptions(screen.getByRole('combobox', { name: 'Maqam' }), 'HIJAZ')
    await user.selectOptions(screen.getByRole('combobox', { name: 'Speed' }), 'FAST')
    await user.click(screen.getByRole('button', { name: 'Compose' }))

    await vi.waitFor(() =>
      expect(asked).toEqual([
        {
          lyrics: 'كلمات',
          mood: 'AUTO',
          speed: 'FAST',
          style: 'AUTO',
          instrument: 'AUTO',
          maqam: 'HIJAZ',
        },
      ]),
    )
  })

  it('plays the melody on the page and keeps the lyrics after leaving it', async () => {
    const browser = globalThis.URL
    browser.createObjectURL = () => 'blob:melody'
    browser.revokeObjectURL = () => {}
    server.use(
      http.get(`${URL}/clips/c1/download`, () => new HttpResponse(new Uint8Array([1, 2, 3]))),
      http.get(`${URL}/clips`, () =>
        HttpResponse.json({
          clips: [],
          quota: { clipsUsed: 0, clipsMax: 10, bytesUsed: 0, bytesMax: 100 },
        }),
      ),
    )
    open([{ ...item, state: 'DONE' }])
    const user = userEvent.setup()

    await user.type(await screen.findByRole('textbox', { name: 'Your lyrics' }), 'كلمات')
    await user.click(await screen.findByRole('button', { name: 'Play' }))
    expect(await screen.findByLabelText('Play', { selector: 'audio' })).toHaveAttribute('src', 'blob:melody')
    await user.click(screen.getByRole('link', { name: 'Open my clips' }))
    await user.click(await screen.findByRole('link', { name: 'Melody' }))

    expect(await screen.findByRole('textbox', { name: 'Your lyrics' })).toHaveValue('كلمات')
  })

  it('lights the syllable that is playing', async () => {
    const browser = globalThis.URL
    browser.createObjectURL = () => 'blob:melody'
    browser.revokeObjectURL = () => {}
    server.use(http.get(`${URL}/clips/c1/download`, () => new HttpResponse(new Uint8Array([1, 2, 3]))))
    const words = [
      [
        { text: 'كل', startMs: 2000, durationMs: 500, wordEnd: false },
        { text: 'مة', startMs: 2500, durationMs: 500, wordEnd: true },
      ],
    ]
    open([{ ...item, state: 'DONE', words }])
    const user = userEvent.setup()

    await user.click(await screen.findByRole('button', { name: 'Play' }))
    const audio = await screen.findByLabelText<HTMLAudioElement>('Play', { selector: 'audio' })
    audio.currentTime = 1.1
    fireEvent.timeUpdate(audio)
    expect(screen.getByText('Get ready… 3')).toBeInTheDocument()

    audio.currentTime = 2.6
    fireEvent.timeUpdate(audio)
    expect(screen.getByText('مة').className).toMatch(/now/)
    expect(screen.getByText('كل').className).toMatch(/sung/)
  })

  it('says what was used and offers another melody of the same lyrics', async () => {
    const asked = open([{ ...item, state: 'DONE' }])
    const user = userEvent.setup()

    expect(await screen.findByText('Joyful · Fast · Eastern · Oud · Rast')).toBeInTheDocument()
    const again = screen.getByRole('button', { name: 'Another melody' })
    expect(again).toBeDisabled()
    await user.type(screen.getByRole('textbox', { name: 'Your lyrics' }), 'كلمات')
    await user.click(again)

    await vi.waitFor(() => expect(asked).toHaveLength(1))
  })
})
