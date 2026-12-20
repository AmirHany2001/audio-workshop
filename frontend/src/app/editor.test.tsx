import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { describe, expect, it, vi } from 'vitest'
import { server } from '../test/server'
import { Providers } from './Providers'
import { routes } from './routes'

// The waveform needs a real browser (canvas, audio decoding). Here it is a stand-in that shows it was asked for.
vi.mock('../features/clips/editor/EditorWave', () => ({
  EditorWave: ({ blob }: { blob: Blob }) => <div data-testid="wave">{blob.size}</div>,
}))

const URL = 'http://localhost/api/v1'
const TOKEN = { accessToken: 'access-1', tokenType: 'Bearer', expiresIn: 900 }
const QUOTA = { clipsUsed: 1, clipsMax: 10, bytesUsed: 1024, bytesMax: 500 * 1024 * 1024 }

const clip = (over: Record<string, unknown> = {}) => ({
  id: 'c1',
  title: 'My song',
  state: 'UPLOADED',
  errorCode: null,
  sourceDurationMs: 60000,
  sourceSizeBytes: 1024 * 1024,
  outputDurationMs: null,
  outputSizeBytes: null,
  createdAt: '2026-12-01T10:00:00Z',
  doneAt: null,
  expiresAt: null,
  ...over,
})

function open(path: string, current: Record<string, unknown>) {
  const asked: string[] = []
  server.use(
    http.post(`${URL}/auth/refresh`, () => HttpResponse.json(TOKEN)),
    http.get(`${URL}/clips`, () => HttpResponse.json({ clips: [current], quota: QUOTA })),
    http.get(`${URL}/clips/c1`, () => HttpResponse.json(current)),
    http.get(`${URL}/clips/c1/source`, () => {
      asked.push('source')
      return new HttpResponse(new Uint8Array([1, 2, 3]), { headers: { 'Content-Type': 'audio/wav' } })
    }),
    http.get(`${URL}/clips/c1/download`, () => {
      asked.push('download')
      return new HttpResponse(new Uint8Array([1, 2, 3, 4]), { headers: { 'Content-Type': 'audio/mpeg' } })
    }),
  )
  render(
    <Providers>
      <RouterProvider router={createMemoryRouter(routes, { initialEntries: [path] })} />
    </Providers>,
  )
  return asked
}

describe('the clips list', () => {
  it('has an Edit button on a clip that waits for its first edit', async () => {
    open('/clips', clip())
    const link = await screen.findByRole('link', { name: 'Edit' })
    expect(link).toHaveAttribute('href', '/clips/c1/edit')
  })
})

describe('the edit screen', () => {
  it('draws the uploaded file before the first edit', async () => {
    const asked = open('/clips/c1/edit', clip())
    expect(await screen.findByTestId('wave')).toHaveTextContent('3')
    expect(asked).toEqual(['source'])
  })

  it('draws the last result when the clip was already edited', async () => {
    const asked = open(
      '/clips/c1/edit',
      clip({ state: 'DONE', outputDurationMs: 30000, outputSizeBytes: 2048, doneAt: '2026-12-01T10:01:00Z' }),
    )
    expect(await screen.findByTestId('wave')).toHaveTextContent('4')
    expect(asked).toEqual(['download'])
  })

  it('does not even fetch a very large file: the numbers are enough', async () => {
    const asked = open('/clips/c1/edit', clip({ sourceSizeBytes: 80 * 1024 * 1024 }))
    expect(await screen.findByText(/waveform is not drawn/)).toBeInTheDocument()
    expect(asked).toEqual([])
  })

  it('cannot be applied until a tool is switched on', async () => {
    const user = userEvent.setup()
    open('/clips/c1/edit', clip())
    const apply = await screen.findByRole('button', { name: 'Apply the edits' })
    expect(apply).toBeDisabled()
    await user.click(screen.getByRole('switch', { name: 'Normalize' }))
    expect(apply).toBeEnabled()
  })

  it('sends only the tools that are on', async () => {
    const user = userEvent.setup()
    let body: unknown
    open('/clips/c1/edit', clip())
    server.use(
      http.post(`${URL}/clips/c1/edits`, async ({ request }) => {
        body = await request.json()
        return HttpResponse.json(clip({ state: 'QUEUED' }), { status: 202 })
      }),
    )
    await user.click(await screen.findByRole('switch', { name: 'Normalize' }))
    await user.click(screen.getByRole('switch', { name: 'Trim' }))
    await user.clear(screen.getByLabelText('End (seconds)'))
    await user.type(screen.getByLabelText('End (seconds)'), '20')
    await user.click(screen.getByRole('button', { name: 'Apply the edits' }))

    await waitFor(() =>
      expect(body).toEqual({
        ops: [{ type: 'TRIM', startMs: 0, endMs: 20000 }, { type: 'NORMALIZE' }],
      }),
    )
    expect(await screen.findByText('In the queue')).toBeInTheDocument()
  })

  it('tells the person when the result is ready', async () => {
    const user = userEvent.setup()
    open('/clips/c1/edit', clip())
    server.use(
      http.post(`${URL}/clips/c1/edits`, () =>
        HttpResponse.json(
          clip({
            state: 'DONE',
            outputDurationMs: 60000,
            outputSizeBytes: 4096,
            doneAt: '2026-12-01T10:02:00Z',
          }),
          { status: 202 },
        ),
      ),
    )
    await user.click(await screen.findByRole('switch', { name: 'Normalize' }))
    await user.click(screen.getByRole('button', { name: 'Apply the edits' }))
    expect(await screen.findByText(/Your edit is ready/)).toBeInTheDocument()
  })

  it('shows the server reason when it refuses the edit', async () => {
    const user = userEvent.setup()
    open('/clips/c1/edit', clip())
    server.use(
      http.post(`${URL}/clips/c1/edits`, () =>
        HttpResponse.json(
          { code: 'EDIT_TOO_SHORT', message: 'The result would be too short.', requestId: 'r' },
          { status: 422 },
        ),
      ),
    )
    await user.click(await screen.findByRole('switch', { name: 'Normalize' }))
    await user.click(screen.getByRole('button', { name: 'Apply the edits' }))
    expect(await screen.findByText('The result would be too short.')).toBeInTheDocument()
  })

  it('stops a trim that cannot work before it is sent', async () => {
    const user = userEvent.setup()
    open('/clips/c1/edit', clip())
    await user.click(await screen.findByRole('switch', { name: 'Trim' }))
    await user.clear(screen.getByLabelText('Start (seconds)'))
    await user.type(screen.getByLabelText('Start (seconds)'), '50')
    await user.clear(screen.getByLabelText('End (seconds)'))
    await user.type(screen.getByLabelText('End (seconds)'), '10')
    expect(screen.getByText(/start must be before the end/)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Apply the edits' })).toBeDisabled()
  })

  it('shows a busy view while the server works, and no tools', async () => {
    open('/clips/c1/edit', clip({ state: 'PROCESSING' }))
    expect(await screen.findByText('Processing')).toBeInTheDocument()
    expect(screen.queryByRole('switch', { name: 'Trim' })).not.toBeInTheDocument()
  })
})
