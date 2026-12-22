import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { server } from '../test/server'
import { Providers } from './Providers'
import { routes } from './routes'

// jsdom has no Web Audio: the player is replaced by one that only records what it is asked to do.
const player = vi.hoisted(() => ({
  plays: [] as { items: { key: number; gain: number; startMs: number }[]; from: number }[],
  stops: 0,
  gains: new Map<number, number>(),
}))
vi.mock('../features/clips/mix/mixPlayer', () => ({
  createMixPlayer: () => ({
    decode: async () => ({ duration: 10, getChannelData: () => new Float32Array([0.2, 0.5, 0.9, 0.4]) }),
    play: async (items: { key: number; gain: number; startMs: number }[], from: number) => {
      player.plays.push({ items, from })
    },
    stop: () => void player.stops++,
    positionMs: () => 0,
    setGain: (key: number, gain: number) => void player.gains.set(key, gain),
    close: () => {},
  }),
}))

const URL = 'http://localhost/api/v1'
const TOKEN = { accessToken: 'access-1', tokenType: 'Bearer', expiresIn: 900 }
const QUOTA = { clipsUsed: 2, clipsMax: 10, bytesUsed: 1, bytesMax: 500 * 1024 * 1024 }

const clip = (id: string, title: string, over: Record<string, unknown> = {}) => ({
  id,
  title,
  state: 'DONE',
  errorCode: null,
  sourceDurationMs: 60000,
  sourceSizeBytes: 1024,
  outputDurationMs: 60000,
  outputSizeBytes: 1024,
  createdAt: '2026-12-01T10:00:00Z',
  doneAt: '2026-12-01T10:01:00Z',
  expiresAt: '2026-12-31T10:00:00Z',
  ...over,
})
const SOUNDS = [
  { id: 's1', slug: 'door-close-1', name: 'Door closes', category: 'doors', durationMs: 700 },
  { id: 's2', slug: 'bell', name: 'Bell', category: 'metal and glass', durationMs: 1400 },
]

function open(path: string, clips = [clip('c1', 'First song'), clip('c2', 'Second song')], quota = QUOTA) {
  server.use(
    http.post(`${URL}/auth/refresh`, () => HttpResponse.json(TOKEN)),
    http.get(`${URL}/clips`, () => HttpResponse.json({ clips, quota })),
    http.get(`${URL}/clips/:id/download`, () => new HttpResponse(new Uint8Array([1, 2, 3]))),
    http.get(`${URL}/sounds`, () => HttpResponse.json(SOUNDS)),
    http.get(`${URL}/sounds/:id/audio`, () => new HttpResponse(new Uint8Array([1, 2, 3]))),
  )
  render(
    <Providers>
      <RouterProvider router={createMemoryRouter(routes, { initialEntries: [path] })} />
    </Providers>,
  )
}

beforeEach(() => {
  player.plays.length = 0
  player.stops = 0
  player.gains.clear()
})

describe('opening the mix', () => {
  it('starts with the chosen clips as rows at level 100% and start 0', async () => {
    open('/mix?clips=c1,c2')

    expect(await screen.findByRole('heading', { level: 1, name: 'Mix' })).toBeInTheDocument()
    expect(await screen.findByText('First song')).toBeInTheDocument()
    expect(screen.getByText('Second song')).toBeInTheDocument()
    expect(screen.getAllByText('100%')).toHaveLength(2)
    expect(
      screen.getByRole('textbox', {
        name: 'Second where First song starts'.replace('Second where', 'Second where'),
      }),
    ).toHaveValue('0.0')
    expect(await screen.findByText('The new clip will be 1:00 long.')).toBeInTheDocument()
  })

  it('leaves out a chosen clip that is not finished and says so', async () => {
    open('/mix?clips=c1,c2', [
      clip('c1', 'First song'),
      clip('c2', 'Second song', { state: 'PROCESSING', outputDurationMs: null }),
    ])

    expect(await screen.findByText('First song')).toBeInTheDocument()
    expect(screen.queryByText('Second song')).not.toBeInTheDocument()
    expect(
      screen.getByText('1 of the chosen clips are not here or not finished, so they were left out.'),
    ).toBeInTheDocument()
  })

  it('is reached from the selection bar with the ticked clips', async () => {
    open('/clips')
    const user = userEvent.setup()

    await user.click(await screen.findByRole('checkbox', { name: 'Select Second song to merge or mix' }))
    await user.click(screen.getByRole('button', { name: 'Mix' }))

    expect(await screen.findByRole('heading', { level: 1, name: 'Mix' })).toBeInTheDocument()
    expect(await screen.findByText('Second song')).toBeInTheDocument()
    expect(screen.queryByText('First song')).not.toBeInTheDocument()
  })
})

describe('the start of a row', () => {
  it('moves earlier and later by a tenth of a second, and takes a typed number', async () => {
    open('/mix?clips=c1,c2')
    const user = userEvent.setup()
    const field = await screen.findByRole('textbox', { name: 'Second where First song starts' })

    expect(screen.getByRole('button', { name: 'Start First song 0.1 seconds earlier' })).toBeDisabled()
    await user.click(screen.getByRole('button', { name: 'Start First song 0.1 seconds later' }))
    expect(field).toHaveValue('0.1')
    await user.click(screen.getByRole('button', { name: 'Start First song 0.1 seconds earlier' }))
    expect(field).toHaveValue('0.0')

    await user.clear(field)
    await user.type(field, '12,4')
    await user.tab()
    expect(field).toHaveValue('12.4')
    expect(screen.getByText('The new clip will be 1:12 long.')).toBeInTheDocument()

    await user.clear(field)
    await user.type(field, 'abc')
    await user.tab()
    expect(field).toHaveValue('12.4')
  })
})

describe('mute, solo and the preview', () => {
  it('a muted row is not heard and the mix needs two rows that are', async () => {
    open('/mix?clips=c1,c2')
    const user = userEvent.setup()

    await user.click(await screen.findByRole('button', { name: 'Mute Second song' }))

    expect(screen.getByText('At least two rows must be heard (not muted).')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Make the mix' })).toBeDisabled()
    await user.click(screen.getByRole('button', { name: 'Mute Second song' }))
    expect(screen.getByRole('button', { name: 'Make the mix' })).toBeEnabled()
  })

  it('plays every row from the playhead, with muted rows at level 0', async () => {
    open('/mix?clips=c1,c2')
    const user = userEvent.setup()
    await user.click(await screen.findByRole('button', { name: 'Solo First song' }))
    await waitFor(() => expect(screen.getByRole('button', { name: 'Play' })).toBeEnabled())

    await user.click(screen.getByRole('button', { name: 'Play' }))

    await waitFor(() => expect(player.plays).toHaveLength(1))
    const { items, from } = player.plays[0]!
    expect(from).toBe(0)
    expect(items.map((i) => i.gain).sort()).toEqual([0, 1]) // the row that is not solo is silent
    expect(await screen.findByRole('button', { name: 'Pause' })).toBeInTheDocument()
  })
})

describe('ready-made sounds', () => {
  it("lists them by category in the person's language and adds one where the playhead is", async () => {
    open('/mix?clips=c1,c2')
    const user = userEvent.setup()
    await screen.findByText('First song')
    expect(await screen.findByRole('heading', { level: 4, name: 'Doors' })).toBeInTheDocument()
    expect(screen.getByRole('heading', { level: 4, name: 'Metal and glass' })).toBeInTheDocument()

    fireEvent.change(screen.getByRole('slider', { name: 'Position in the mix' }), {
      target: { value: '12000' },
    })
    await user.click(screen.getByRole('button', { name: 'Add Door closes at the playhead' }))

    const row = (await screen.findAllByRole('listitem')).find(
      (li) => li.getAttribute('aria-label') === 'Door closes',
    )!
    expect(within(row).getByRole('textbox', { name: 'Second where Door closes starts' })).toHaveValue('12.0')
    expect(within(row).getByText('Sound')).toBeInTheDocument()
  })
})

describe('the timeline above the rows', () => {
  it('shows each sound as a tag at its second, moved with the arrow keys and in step with the row number', async () => {
    open('/mix?clips=c1,c2')
    const user = userEvent.setup()
    await screen.findByText('First song')
    fireEvent.change(screen.getByRole('slider', { name: 'Position in the mix' }), {
      target: { value: '12000' },
    })
    await user.click(await screen.findByRole('button', { name: 'Add Door closes at the playhead' }))

    const tag = await screen.findByRole('slider', { name: 'Move Door closes in time' })
    expect(tag).toHaveAttribute('aria-valuenow', '12000')
    expect(tag).toHaveAttribute('aria-valuetext', 'starts at 12.0 seconds')

    tag.focus()
    await user.keyboard('{ArrowRight}{ArrowRight}')
    expect(tag).toHaveAttribute('aria-valuenow', '12200')
    expect(screen.getByRole('textbox', { name: 'Second where Door closes starts' })).toHaveValue('12.2')

    await user.keyboard('{Shift>}{ArrowLeft}{/Shift}')
    expect(tag).toHaveAttribute('aria-valuenow', '11200')

    await user.click(screen.getByRole('button', { name: 'Start Door closes 0.1 seconds later' }))
    expect(tag).toHaveAttribute('aria-valuenow', '11300')
  })

  it('has no tag for a clip, only for sounds', async () => {
    open('/mix?clips=c1,c2')
    await screen.findByText('First song')
    expect(screen.getByTestId('timeline')).toBeInTheDocument()
    expect(screen.queryAllByRole('slider', { name: /in time$/ })).toHaveLength(0)
  })
})

describe('making the mix', () => {
  it('sends the heard rows with their level and start, then returns to the list', async () => {
    let sent: unknown = null
    server.use(
      http.post(`${URL}/clips/mix`, async ({ request }) => {
        sent = await request.json()
        return HttpResponse.json(clip('new', 'Mix', { state: 'QUEUED', outputDurationMs: null }), {
          status: 202,
        })
      }),
    )
    open('/mix?clips=c1,c2')
    const user = userEvent.setup()
    await screen.findByText('First song')
    fireEvent.change(screen.getByRole('slider', { name: 'Level of Second song' }), {
      target: { value: '50' },
    })
    fireEvent.change(screen.getByRole('slider', { name: 'Position in the mix' }), {
      target: { value: '5000' },
    })
    await user.click(await screen.findByRole('button', { name: 'Add Bell at the playhead' }))
    await user.click(screen.getByRole('button', { name: 'Mute First song' }))

    await user.click(screen.getByRole('button', { name: 'Make the mix' }))

    await waitFor(() =>
      expect(sent).toEqual({
        inputs: [
          { clipId: 'c2', gain: 0.5, startMs: 0 },
          { soundId: 's2', gain: 1, startMs: 5000 },
        ],
        title: 'Mix',
      }),
    )
    expect(await screen.findByRole('heading', { level: 1, name: 'My clips' })).toBeInTheDocument()
  })

  it("needs one of the person's own clips, not only sounds", async () => {
    open('/mix?clips=c1')
    const user = userEvent.setup()
    await screen.findByText('First song')

    await user.click(await screen.findByRole('button', { name: 'Add Bell at the playhead' }))
    await user.click(screen.getByRole('button', { name: 'Mute First song' }))
    await user.click(screen.getByRole('button', { name: 'Add Door closes at the playhead' }))

    expect(screen.getByText('Keep at least one of your own clips in the mix.')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Make the mix' })).toBeDisabled()
  })

  it('shows the server answer and stays on the page when it refuses', async () => {
    server.use(
      http.post(`${URL}/clips/mix`, () =>
        HttpResponse.json(
          { code: 'CLIP_BUSY', message: 'This clip is busy right now.', requestId: 'r1', fieldErrors: [] },
          { status: 409 },
        ),
      ),
    )
    open('/mix?clips=c1,c2')
    const user = userEvent.setup()
    await screen.findByText('First song')

    await user.click(screen.getByRole('button', { name: 'Make the mix' }))

    expect(await screen.findByText('This clip is busy right now.')).toBeInTheDocument()
    expect(screen.getByRole('heading', { level: 1, name: 'Mix' })).toBeInTheDocument()
  })
})
