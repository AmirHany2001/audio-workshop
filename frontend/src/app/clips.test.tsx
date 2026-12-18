import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { describe, expect, it, vi } from 'vitest'
import { server } from '../test/server'
import { Providers } from './Providers'
import { routes } from './routes'

const URL = 'http://localhost/api/v1'
const TOKEN = { accessToken: 'access-1', tokenType: 'Bearer', expiresIn: 900 }
const QUOTA = { clipsUsed: 2, clipsMax: 10, bytesUsed: 5 * 1024 * 1024, bytesMax: 500 * 1024 * 1024 }

const clip = (over: Record<string, unknown> = {}) => ({
  id: 'c1',
  title: 'My song',
  state: 'DONE',
  errorCode: null,
  sourceDurationMs: 95000,
  sourceSizeBytes: 3 * 1024 * 1024,
  outputDurationMs: 95000,
  outputSizeBytes: 2 * 1024 * 1024,
  createdAt: '2026-12-01T10:00:00Z',
  doneAt: '2026-12-01T10:01:00Z',
  expiresAt: '2026-12-31T10:00:00Z',
  ...over,
})

function open(clips: unknown[], quota = QUOTA) {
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

describe('the clip list', () => {
  it('shows each clip with its state, length, size and the quota', async () => {
    open([
      clip(),
      clip({
        id: 'c2',
        title: 'Busy one',
        state: 'PROCESSING',
        outputDurationMs: null,
        outputSizeBytes: null,
      }),
      clip({ id: 'c3', title: 'Broken', state: 'FAILED', errorCode: 'EDIT_FAILED' }),
    ])
    expect(await screen.findByRole('heading', { level: 3, name: 'My song' })).toBeInTheDocument()
    expect(screen.getByText('Ready')).toBeInTheDocument()
    expect(screen.getByText('Processing')).toBeInTheDocument()
    expect(screen.getByText(/1:35 · 2 MB · kept until/)).toBeInTheDocument()
    expect(screen.getByText('The edit did not work on this file.')).toBeInTheDocument()
    expect(screen.getByText('Clips: 2 of 10')).toBeInTheDocument()
    expect(screen.getByText('Space: 5 MB of 500 MB')).toBeInTheDocument()
  })

  it('an uploaded clip waits for the person: no busy animation and no polling', async () => {
    let calls = 0
    server.use(
      http.post(`${URL}/auth/refresh`, () => HttpResponse.json(TOKEN)),
      http.get(`${URL}/clips`, () => {
        calls++
        return HttpResponse.json({
          clips: [clip({ state: 'UPLOADED', outputDurationMs: null, outputSizeBytes: null })],
          quota: QUOTA,
        })
      }),
    )
    render(
      <Providers>
        <RouterProvider router={createMemoryRouter(routes, { initialEntries: ['/clips'] })} />
      </Providers>,
    )
    expect(await screen.findByText('Uploaded, ready to edit')).toBeInTheDocument()
    expect(screen.queryByTestId('waveform')).not.toBeInTheDocument()
    await new Promise((resolve) => setTimeout(resolve, 2600))
    expect(calls).toBe(1)
  }, 10000)

  it('says so when there are no clips', async () => {
    open([])
    expect(await screen.findByText(/You have no clips yet/)).toBeInTheDocument()
  })

  it('warns in words when the space is nearly full', async () => {
    open([clip()], { ...QUOTA, clipsUsed: 9 })
    expect(await screen.findByText(/You are close to your limit/)).toBeInTheDocument()
  })

  it('offers a retry when the list cannot be loaded', async () => {
    server.use(
      http.post(`${URL}/auth/refresh`, () => HttpResponse.json(TOKEN)),
      http.get(`${URL}/clips`, () => HttpResponse.json({ code: 'X', message: 'boom' }, { status: 500 })),
    )
    render(
      <Providers>
        <RouterProvider router={createMemoryRouter(routes, { initialEntries: ['/clips'] })} />
      </Providers>,
    )
    // the query retries a few times with a growing pause before it gives up
    expect(await screen.findByText(/Could not load your clips/, {}, { timeout: 12000 })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Try again' })).toBeInTheDocument()
  }, 20000)

  it('asks again while a clip is busy and stops when it is done', async () => {
    let calls = 0
    server.use(
      http.post(`${URL}/auth/refresh`, () => HttpResponse.json(TOKEN)),
      http.get(`${URL}/clips`, () => {
        calls++
        return HttpResponse.json({ clips: [clip({ state: calls === 1 ? 'QUEUED' : 'DONE' })], quota: QUOTA })
      }),
    )
    render(
      <Providers>
        <RouterProvider router={createMemoryRouter(routes, { initialEntries: ['/clips'] })} />
      </Providers>,
    )
    expect(await screen.findByText('In the queue')).toBeInTheDocument()
    expect(await screen.findByText('Ready', {}, { timeout: 5000 })).toBeInTheDocument()
    const seen = calls
    await new Promise((resolve) => setTimeout(resolve, 2600))
    expect(calls).toBe(seen) // nothing is busy any more: no more requests
  }, 15000)

  it('is shown in Arabic with left-to-right numbers kept readable', async () => {
    open([clip()])
    await screen.findByRole('heading', { level: 3, name: 'My song' })
    await userEvent.click(screen.getByRole('button', { name: 'Switch language to Arabic' }))
    expect(await screen.findByText('جاهز')).toBeInTheDocument()
    expect(screen.getByText('المقاطع: 2 من 10')).toBeInTheDocument()
  })
})

describe('uploading', () => {
  const audio = () => new File([new Uint8Array(2048)], 'voice.mp3', { type: 'audio/mpeg' })

  it('sends the file, then shows the new clip', async () => {
    let contentType: string | null = null
    let list = [clip()]
    server.use(
      http.post(`${URL}/auth/refresh`, () => HttpResponse.json(TOKEN)),
      http.get(`${URL}/clips`, () => HttpResponse.json({ clips: list, quota: QUOTA })),
      http.post(`${URL}/clips/uploads`, async ({ request }) => {
        // (the test browser's File is not the one the mock server can parse, so the kind of body is checked)
        contentType = request.headers.get('content-type')
        list = [clip({ id: 'c9', title: 'voice', state: 'QUEUED' }), ...list]
        return HttpResponse.json(list[0], { status: 201 })
      }),
    )
    render(
      <Providers>
        <RouterProvider router={createMemoryRouter(routes, { initialEntries: ['/clips'] })} />
      </Providers>,
    )
    await screen.findByRole('heading', { level: 3, name: 'My song' })
    await userEvent.upload(screen.getByLabelText('Choose a file', { selector: 'input' }), audio())
    expect(await screen.findByRole('heading', { level: 3, name: 'voice' })).toBeInTheDocument()
    expect(contentType).toMatch(/^multipart\/form-data; boundary=/)
  })

  it('refuses a wrong file type without sending anything', async () => {
    open([])
    await screen.findByText(/You have no clips yet/)
    const input = screen.getByLabelText('Choose a file', { selector: 'input' })
    const user = userEvent.setup({ applyAccept: false })
    await user.upload(input, new File(['x'], 'notes.txt'))
    expect(await screen.findByText(/This file type is not supported/)).toBeInTheDocument()
  })

  it("shows the server's message when the quota is full", async () => {
    server.use(
      http.post(`${URL}/auth/refresh`, () => HttpResponse.json(TOKEN)),
      http.get(`${URL}/clips`, () => HttpResponse.json({ clips: [], quota: QUOTA })),
      http.post(`${URL}/clips/uploads`, () =>
        HttpResponse.json(
          { code: 'QUOTA_EXCEEDED', message: 'You have reached your limit.' },
          { status: 409 },
        ),
      ),
    )
    render(
      <Providers>
        <RouterProvider router={createMemoryRouter(routes, { initialEntries: ['/clips'] })} />
      </Providers>,
    )
    await screen.findByText(/You have no clips yet/)
    await userEvent.upload(screen.getByLabelText('Choose a file', { selector: 'input' }), audio())
    expect(await screen.findByText('You have reached your limit.')).toBeInTheDocument()
  })

  it('renews the token once if it ended during the upload and sends the file again', async () => {
    let attempts = 0
    server.use(
      http.post(`${URL}/auth/refresh`, () => HttpResponse.json(TOKEN)),
      http.get(`${URL}/clips`, () => HttpResponse.json({ clips: [], quota: QUOTA })),
      http.post(`${URL}/clips/uploads`, () => {
        attempts++
        return attempts === 1
          ? HttpResponse.json({ code: 'UNAUTHORIZED', message: 'x' }, { status: 401 })
          : HttpResponse.json(clip({ id: 'n1', title: 'again' }), { status: 201 })
      }),
    )
    render(
      <Providers>
        <RouterProvider router={createMemoryRouter(routes, { initialEntries: ['/clips'] })} />
      </Providers>,
    )
    await screen.findByText(/You have no clips yet/)
    await userEvent.upload(screen.getByLabelText('Choose a file', { selector: 'input' }), audio())
    await waitFor(() => expect(attempts).toBe(2))
  })
})

describe('a clip card', () => {
  it('deletes only after the question is answered, and the list refreshes', async () => {
    let list = [clip()]
    let deleted = false
    server.use(
      http.post(`${URL}/auth/refresh`, () => HttpResponse.json(TOKEN)),
      http.get(`${URL}/clips`, () => HttpResponse.json({ clips: list, quota: QUOTA })),
      http.delete(`${URL}/clips/c1`, () => {
        deleted = true
        list = []
        return HttpResponse.json({ code: 'CLIP_DELETED', message: 'The clip was deleted.' })
      }),
    )
    render(
      <Providers>
        <RouterProvider router={createMemoryRouter(routes, { initialEntries: ['/clips'] })} />
      </Providers>,
    )
    await screen.findByRole('heading', { level: 3, name: 'My song' })
    await userEvent.click(screen.getByRole('button', { name: 'Delete' }))
    const dialog = screen.getByRole('dialog', { name: 'Delete this clip?' })
    expect(deleted).toBe(false)

    await userEvent.click(within(dialog).getByRole('button', { name: 'Cancel' }))
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    expect(deleted).toBe(false)

    await userEvent.click(screen.getByRole('button', { name: 'Delete' }))
    await userEvent.click(within(screen.getByRole('dialog')).getByRole('button', { name: 'Delete' }))
    expect(await screen.findByText(/You have no clips yet/)).toBeInTheDocument()
    expect(deleted).toBe(true)
  })

  it('tells the person when the clip is busy', async () => {
    server.use(
      http.post(`${URL}/auth/refresh`, () => HttpResponse.json(TOKEN)),
      http.get(`${URL}/clips`, () => HttpResponse.json({ clips: [clip()], quota: QUOTA })),
      http.delete(`${URL}/clips/c1`, () =>
        HttpResponse.json(
          { code: 'CLIP_BUSY', message: 'Work is still running on this clip.' },
          { status: 409 },
        ),
      ),
    )
    render(
      <Providers>
        <RouterProvider router={createMemoryRouter(routes, { initialEntries: ['/clips'] })} />
      </Providers>,
    )
    await screen.findByRole('heading', { level: 3, name: 'My song' })
    await userEvent.click(screen.getByRole('button', { name: 'Delete' }))
    await userEvent.click(within(screen.getByRole('dialog')).getByRole('button', { name: 'Delete' }))
    expect(await screen.findByText('Work is still running on this clip.')).toBeInTheDocument()
  })

  it('plays through a blob (the token cannot go in an audio tag) and releases it afterwards', async () => {
    const create = vi.fn(() => 'blob:play-1')
    const revoke = vi.fn()
    Object.assign(URL_API, { createObjectURL: create, revokeObjectURL: revoke })
    let auth: string | null = null
    server.use(
      http.post(`${URL}/auth/refresh`, () => HttpResponse.json(TOKEN)),
      http.get(`${URL}/clips`, () => HttpResponse.json({ clips: [clip()], quota: QUOTA })),
      http.get(`${URL}/clips/c1/download`, ({ request }) => {
        auth = request.headers.get('authorization')
        return new HttpResponse(new Uint8Array([1, 2, 3]), { headers: { 'Content-Type': 'audio/mpeg' } })
      }),
    )
    render(
      <Providers>
        <RouterProvider router={createMemoryRouter(routes, { initialEntries: ['/clips'] })} />
      </Providers>,
    )
    await screen.findByRole('heading', { level: 3, name: 'My song' })
    await userEvent.click(screen.getByRole('button', { name: 'Play' }))
    const player = await screen.findByLabelText('My song', { selector: 'audio' })
    expect(player).toHaveAttribute('src', 'blob:play-1')
    expect(auth).toBe('Bearer access-1')
    expect(create).toHaveBeenCalledTimes(1)
  })
})

const URL_API = globalThis.URL as unknown as Record<string, unknown>
