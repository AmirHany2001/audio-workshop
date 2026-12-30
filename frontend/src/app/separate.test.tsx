import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { server } from '../test/server'
import { Providers } from './Providers'
import { routes } from './routes'

// jsdom has no Web Audio: the player only records what it is asked to do.
const player = vi.hoisted(() => ({ plays: [] as number[][], gains: new Map<number, number>() }))
vi.mock('../features/clips/mix/mixPlayer', () => ({
  createMixPlayer: () => ({
    decode: async () => ({ duration: 10 }),
    play: async (items: { gain: number }[]) => void player.plays.push(items.map((item) => item.gain)),
    stop: () => {},
    positionMs: () => 0,
    setGain: (key: number, gain: number) => void player.gains.set(key, gain),
    close: () => {},
  }),
}))

const URL = 'http://localhost/api/v1'
const CLIP = {
  id: 'c1',
  title: 'My song',
  state: 'DONE',
  errorCode: null,
  sourceDurationMs: 10000,
  sourceSizeBytes: 1024,
  outputDurationMs: 10000,
  outputSizeBytes: 1024,
  createdAt: '2026-12-01T10:00:00Z',
  doneAt: '2026-12-01T10:01:00Z',
  expiresAt: '2026-12-31T10:00:00Z',
}
const stem = (name: string) => ({ name, sizeBytes: 100, durationMs: 10000, saved: false })
const done = {
  id: 's1',
  mode: 'TWO',
  state: 'DONE',
  errorCode: null,
  expiresAt: '2026-12-31T10:00:00Z',
  stems: [stem('music'), stem('vocals')],
}

function open(items: unknown[], over: Record<string, unknown> = {}) {
  server.use(
    http.post(`${URL}/auth/refresh`, () =>
      HttpResponse.json({ accessToken: 'a', tokenType: 'Bearer', expiresIn: 900 }),
    ),
    http.get(`${URL}/clips/c1`, () => HttpResponse.json(CLIP)),
    http.get(`${URL}/clips/c1/separations`, () =>
      HttpResponse.json({ available: true, remainingToday: 5, maxDurationMs: 305000, items, ...over }),
    ),
    http.get(`${URL}/separations/s1/stems/:name`, () => new HttpResponse(new Uint8Array([1, 2, 3]))),
  )
  render(
    <Providers>
      <RouterProvider router={createMemoryRouter(routes, { initialEntries: ['/clips/c1/separate'] })} />
    </Providers>,
  )
}

beforeEach(() => {
  player.plays.length = 0
  player.gains.clear()
})

describe('splitting a clip', () => {
  it('asks for the chosen number of parts', async () => {
    let asked: unknown
    server.use(
      http.post(`${URL}/clips/c1/separations`, async ({ request }) => {
        asked = await request.json()
        return HttpResponse.json({ ...done, state: 'QUEUED', stems: [] }, { status: 202 })
      }),
    )
    open([])
    const user = userEvent.setup()

    await user.click(await screen.findByRole('button', { name: /Four parts/ }))
    await user.click(screen.getByRole('button', { name: 'Split' }))

    await vi.waitFor(() => expect(asked).toEqual({ mode: 'FOUR' }))
  })

  it('plays the parts together, mutes one at once and saves it as a clip', async () => {
    let saved: unknown
    server.use(
      http.post(`${URL}/separations/s1/stems/vocals/save`, async ({ request }) => {
        saved = await request.json()
        return HttpResponse.json({ clipId: 'c9' }, { status: 201 })
      }),
    )
    open([done])
    const user = userEvent.setup()

    const play = await screen.findByRole('button', { name: 'Play' })
    await vi.waitFor(() => expect(play).toBeEnabled())
    await user.click(play)
    expect(player.plays).toEqual([[1, 1]])

    const voice = screen.getByRole('listitem', { name: 'Voice' })
    await user.click(within(voice).getByRole('button', { name: /^Mute/ }))
    expect(player.gains.get(0)).toBe(0)
    expect(player.gains.get(1)).toBe(1)

    await user.click(within(voice).getByRole('button', { name: 'Save Voice' }))
    await vi.waitFor(() => expect(saved).toEqual({ title: 'My song (Voice)' }))
  })

  it('says so when splitting is switched off', async () => {
    open([], { available: false })

    expect(await screen.findByText('Splitting is not available right now.')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Split' })).not.toBeInTheDocument()
  })
})
