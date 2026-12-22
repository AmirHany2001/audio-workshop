import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { beforeEach, describe, expect, it } from 'vitest'
import { server } from '../test/server'
import { Providers } from './Providers'
import { routes } from './routes'

const URL = 'http://localhost/api/v1'
const TOKEN = { accessToken: 'access-1', tokenType: 'Bearer', expiresIn: 900 }
const QUOTA = { clipsUsed: 3, clipsMax: 10, bytesUsed: 5 * 1024 * 1024, bytesMax: 500 * 1024 * 1024 }

const clip = (over: Record<string, unknown> = {}) => ({
  id: 'c1',
  title: 'First song',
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

const CLIPS = [
  clip(),
  clip({ id: 'c2', title: 'Second song', outputDurationMs: 90000 }),
  clip({ id: 'c3', title: 'Third song', outputDurationMs: 3000 }),
  clip({ id: 'c4', title: 'Busy one', state: 'PROCESSING', outputDurationMs: null, outputSizeBytes: null }),
]

function open(clips: unknown[] = CLIPS, quota = QUOTA) {
  server.use(
    http.post(`${URL}/auth/refresh`, () => HttpResponse.json(TOKEN)),
    http.get(`${URL}/clips`, () => HttpResponse.json({ clips, quota })),
  )
  render(
    <Providers>
      <RouterProvider router={createMemoryRouter(routes, { initialEntries: ['/clips'] })} />
    </Providers>,
  )
}

const box = (title: string) => screen.findByRole('checkbox', { name: `Select ${title} to merge or mix` })

beforeEach(() => sessionStorage.clear())

describe('choosing clips to merge', () => {
  it('only finished clips can be ticked, and the reason is written once something is ticked', async () => {
    open()
    const user = userEvent.setup()
    expect(await box('Busy one')).toBeDisabled()
    expect(screen.queryByText('Only finished clips can be joined.')).not.toBeInTheDocument()

    await user.click(await box('First song'))

    expect(await screen.findByText('Selected: 1')).toBeInTheDocument()
    expect(screen.getByText('Only finished clips can be joined.')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Merge' })).toBeDisabled()
    expect(screen.getByText('Tick at least two finished clips to join them.')).toBeInTheDocument()

    await user.click(await box('Second song'))
    expect(await screen.findByText('Selected: 2')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Merge' })).toBeEnabled()

    await user.click(screen.getByRole('button', { name: 'Clear selection' }))
    expect(screen.queryByText('Selected: 2')).not.toBeInTheDocument()
  })
})

describe('the merge dialog', () => {
  async function tick(user: ReturnType<typeof userEvent.setup>, ...titles: string[]) {
    for (const title of titles) await user.click(await box(title))
    await user.click(screen.getByRole('button', { name: 'Merge' }))
    return await screen.findByRole('dialog', { name: 'Merge clips' })
  }

  it('starts in the order of ticking, shows the length of the result and sends the order, overlap and name', async () => {
    let sent: unknown = null
    server.use(
      http.post(`${URL}/clips/merge`, async ({ request }) => {
        sent = await request.json()
        return HttpResponse.json(clip({ id: 'new', title: 'Merged', state: 'QUEUED' }), { status: 202 })
      }),
    )
    open()
    const user = userEvent.setup()
    const dialog = await tick(user, 'Second song', 'First song')

    const names = within(dialog)
      .getAllByRole('listitem')
      .map((li) => li.textContent)
    expect(names[0]).toContain('Second song')
    expect(names[1]).toContain('First song')
    // 90 s + 60 s - one 2 s overlap = 148 s
    expect(within(dialog).getByText('The new clip will be 2:28 long.')).toBeInTheDocument()

    await user.click(within(dialog).getByRole('button', { name: 'Move Second song down' }))
    expect(within(dialog).getAllByRole('listitem')[0]!.textContent).toContain('First song')

    await user.click(within(dialog).getByRole('button', { name: 'Merge' }))

    await waitFor(() => expect(sent).toEqual({ clipIds: ['c1', 'c2'], crossfadeMs: 2000, title: 'Merged' }))
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
    expect(screen.queryByText('Selected: 2')).not.toBeInTheDocument()
  })

  it('lets the person repeat a clip, remove a row and name the result', async () => {
    let sent: { clipIds: string[]; title: string } | null = null
    server.use(
      http.post(`${URL}/clips/merge`, async ({ request }) => {
        sent = (await request.json()) as { clipIds: string[]; title: string }
        return HttpResponse.json(clip({ id: 'new', state: 'QUEUED' }), { status: 202 })
      }),
    )
    open()
    const user = userEvent.setup()
    const dialog = await tick(user, 'First song', 'Second song')

    await user.click(within(dialog).getByRole('button', { name: 'Repeat First song right after it' }))
    expect(within(dialog).getAllByRole('listitem')).toHaveLength(3)
    await user.click(within(dialog).getByRole('button', { name: 'Remove Second song from the merge' }))
    const name = within(dialog).getByRole('textbox', { name: 'Name of the new clip' })
    await user.clear(name)
    await user.type(name, 'Loop of the song')
    await user.click(within(dialog).getByRole('button', { name: 'Merge' }))

    await waitFor(() =>
      expect(sent).toEqual({ clipIds: ['c1', 'c1'], crossfadeMs: 2000, title: 'Loop of the song' }),
    )
  })

  it('explains a clip that is too short for the overlap and does not send', async () => {
    open()
    const user = userEvent.setup()
    const dialog = await tick(user, 'First song', 'Third song') // the third is 3 s, less than twice 2 s

    expect(within(dialog).getByText(/at least twice as long as the overlap/)).toBeInTheDocument()
    expect(within(dialog).getByRole('button', { name: 'Merge' })).toBeDisabled()
  })

  it('shows the server answer when the merge is refused and keeps the dialog', async () => {
    server.use(
      http.post(`${URL}/clips/merge`, () =>
        HttpResponse.json(
          { code: 'CLIP_BUSY', message: 'This clip is busy right now.', requestId: 'r1', fieldErrors: [] },
          { status: 409 },
        ),
      ),
    )
    open()
    const user = userEvent.setup()
    const dialog = await tick(user, 'First song', 'Second song')

    await user.click(within(dialog).getByRole('button', { name: 'Merge' }))

    expect(await within(dialog).findByText('This clip is busy right now.')).toBeInTheDocument()
    expect(screen.getByRole('dialog')).toBeInTheDocument()
  })

  it('closes with Escape without sending anything', async () => {
    let calls = 0
    server.use(http.post(`${URL}/clips/merge`, () => (calls++, HttpResponse.json({}, { status: 202 }))))
    open()
    const user = userEvent.setup()
    await tick(user, 'First song', 'Second song')

    await user.keyboard('{Escape}')

    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
    expect(calls).toBe(0)
    expect(screen.getByText('Selected: 2')).toBeInTheDocument()
  })

  it('warns when there is no room for one more clip', async () => {
    open(CLIPS, { ...QUOTA, clipsUsed: 10 })
    const user = userEvent.setup()
    const dialog = await tick(user, 'First song', 'Second song')

    expect(within(dialog).getByText(/no room for one more clip/)).toBeInTheDocument()
    expect(within(dialog).getByRole('button', { name: 'Merge' })).toBeDisabled()
  })
})

describe('renaming a clip', () => {
  it('saves the new name and asks for the list again', async () => {
    let sent: unknown = null
    let title = 'First song'
    server.use(
      http.post(`${URL}/auth/refresh`, () => HttpResponse.json(TOKEN)),
      http.get(`${URL}/clips`, () => HttpResponse.json({ clips: [clip({ title })], quota: QUOTA })),
      http.patch(`${URL}/clips/c1`, async ({ request }) => {
        sent = await request.json()
        title = (sent as { title: string }).title
        return HttpResponse.json(clip({ title }))
      }),
    )
    render(
      <Providers>
        <RouterProvider router={createMemoryRouter(routes, { initialEntries: ['/clips'] })} />
      </Providers>,
    )
    const user = userEvent.setup()

    await user.click(await screen.findByRole('button', { name: 'Rename' }))
    const field = screen.getByRole('textbox', { name: 'Clip name' })
    await user.clear(field)
    await user.type(field, '  Wedding song ')
    await user.click(screen.getByRole('button', { name: 'Save' }))

    await waitFor(() => expect(sent).toEqual({ title: 'Wedding song' }))
    expect(await screen.findByRole('heading', { level: 3, name: 'Wedding song' })).toBeInTheDocument()
    expect(screen.queryByRole('textbox', { name: 'Clip name' })).not.toBeInTheDocument()
  })

  it('shows the server message and keeps the form, and a working clip has no rename button', async () => {
    server.use(
      http.patch(`${URL}/clips/c1`, () =>
        HttpResponse.json(
          { code: 'CLIP_BUSY', message: 'This clip is busy right now.', requestId: 'r1', fieldErrors: [] },
          { status: 409 },
        ),
      ),
    )
    open([clip(), clip({ id: 'c4', title: 'Busy one', state: 'QUEUED', outputDurationMs: null })])
    const user = userEvent.setup()

    expect(await screen.findAllByRole('button', { name: 'Rename' })).toHaveLength(1)
    await user.click(screen.getByRole('button', { name: 'Rename' }))
    await user.click(screen.getByRole('button', { name: 'Save' }))

    expect(await screen.findByText('This clip is busy right now.')).toBeInTheDocument()
    expect(screen.getByRole('textbox', { name: 'Clip name' })).toBeInTheDocument()
  })
})
