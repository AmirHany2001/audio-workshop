import { fireEvent, render, screen, waitFor } from '@testing-library/react'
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

// jsdom cannot decode audio: the preview gets one second of silence instead.
vi.mock('../features/clips/editor/decodeMono', () => ({
  decodeMono: async () => ({ samples: new Float32Array(1000), sampleRate: 1000 }),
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

  it('cannot be applied until a tool is chosen', async () => {
    const user = userEvent.setup()
    open('/clips/c1/edit', clip())
    const apply = await screen.findByRole('button', { name: 'Apply the edits' })
    expect(apply).toBeDisabled()
    await user.click(screen.getByRole('button', { name: 'Normalize' }))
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
    await user.click(await screen.findByRole('button', { name: 'Normalize' }))
    await user.click(screen.getByRole('button', { name: 'Trim' }))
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
    await user.click(await screen.findByRole('button', { name: 'Normalize' }))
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
    await user.click(await screen.findByRole('button', { name: 'Normalize' }))
    await user.click(screen.getByRole('button', { name: 'Apply the edits' }))
    expect(await screen.findByText('The result would be too short.')).toBeInTheDocument()
  })

  it('stops a trim that cannot work before it is sent', async () => {
    const user = userEvent.setup()
    open('/clips/c1/edit', clip())
    await user.click(await screen.findByRole('button', { name: 'Trim' }))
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
    expect(screen.queryByRole('button', { name: 'Trim' })).not.toBeInTheDocument()
  })
})

describe('categories and the chain of chosen tools', () => {
  it('shows the tools of a category and moves to another with the tabs', async () => {
    const user = userEvent.setup()
    open('/clips/c1/edit', clip())
    expect(await screen.findByRole('tab', { name: 'Cut and level', selected: true })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Speed' })).not.toBeInTheDocument()

    await user.click(screen.getByRole('tab', { name: 'Tone' }))

    expect(screen.getByRole('tab', { name: 'Tone', selected: true })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Speed' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Trim' })).not.toBeInTheDocument()
  })

  it('moves between tabs with the arrow keys', async () => {
    const user = userEvent.setup()
    open('/clips/c1/edit', clip())
    const first = await screen.findByRole('tab', { name: 'Cut and level' })
    first.focus()
    await user.keyboard('{ArrowRight}')
    expect(screen.getByRole('tab', { name: 'Tone', selected: true })).toHaveFocus()
  })

  it('collects the chosen tools as chips in the fixed order, and a chip can be removed', async () => {
    const user = userEvent.setup()
    open('/clips/c1/edit', clip())
    await user.click(await screen.findByRole('button', { name: 'Normalize' }))
    await user.click(screen.getByRole('button', { name: 'Fade' }))
    await user.click(screen.getByRole('button', { name: 'Trim' }))

    const chips = screen.getAllByRole('button', { name: /^Edit / }).map((b) => b.textContent)
    expect(chips).toEqual(['Trim', 'Fade', 'Normalize'])
    expect(screen.getByText(/The order is fixed/)).toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: 'Remove Fade' }))
    expect(screen.getAllByRole('button', { name: /^Edit / }).map((b) => b.textContent)).toEqual([
      'Trim',
      'Normalize',
    ])
  })

  it('shows the numbers of the chosen tool, and again when its chip is pressed', async () => {
    const user = userEvent.setup()
    open('/clips/c1/edit', clip())
    await user.click(await screen.findByRole('button', { name: 'Fade' }))
    expect(screen.getByLabelText('Fade in (seconds)')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Volume' }))
    expect(screen.queryByLabelText('Fade in (seconds)')).not.toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: 'Edit Fade' }))
    expect(screen.getByLabelText('Fade in (seconds)')).toBeInTheDocument()
  })

  it('offers the Mix screen with this clip under Sounds', async () => {
    const user = userEvent.setup()
    open('/clips/c1/edit', clip({ state: 'DONE', outputDurationMs: 30000 }))
    await user.click(await screen.findByRole('tab', { name: 'Sounds' }))
    expect(screen.getByRole('link', { name: 'Open the Mix screen with this clip' })).toHaveAttribute(
      'href',
      '/mix?clips=c1',
    )
  })

  it('does not send an unfinished clip to the Mix screen', async () => {
    const user = userEvent.setup()
    open('/clips/c1/edit', clip())
    await user.click(await screen.findByRole('tab', { name: 'Sounds' }))

    expect(screen.queryByRole('link', { name: 'Open the Mix screen with this clip' })).toBeNull()
    expect(screen.getByText(/not finished yet/)).toBeInTheDocument()
  })
})

describe('the new tools on the screen', () => {
  it('sends pitch, loop and a chosen echo with their numbers', async () => {
    const user = userEvent.setup()
    let body: unknown
    open('/clips/c1/edit', clip())
    server.use(
      http.post(`${URL}/clips/c1/edits`, async ({ request }) => {
        body = await request.json()
        return HttpResponse.json(clip({ state: 'QUEUED' }), { status: 202 })
      }),
    )
    await user.click(await screen.findByRole('tab', { name: 'Tone' }))
    await user.click(screen.getByRole('button', { name: 'Pitch' }))
    await user.click(screen.getByRole('tab', { name: 'Effects' }))
    await user.click(screen.getByRole('button', { name: 'Loop' }))
    await user.click(screen.getByRole('button', { name: 'Echo' }))
    await user.click(screen.getByRole('button', { name: 'Big hall' }))
    expect(screen.getByText(/The player above does not apply/)).toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: 'Apply the edits' }))

    await waitFor(() =>
      expect(body).toEqual({
        ops: [
          { type: 'PITCH', semitones: 2 },
          { type: 'LOOP', times: 2 },
          { type: 'ECHO', delayMs: 600, decay: 0.6 },
        ],
      }),
    )
  })

  it('asks to move a slider before an equaliser can be applied, and offers the ten bands', async () => {
    const user = userEvent.setup()
    open('/clips/c1/edit', clip())
    await user.click(await screen.findByRole('tab', { name: 'Tone' }))
    await user.click(screen.getByRole('button', { name: 'Equaliser' }))
    const apply = screen.getByRole('button', { name: 'Apply the edits' })
    expect(apply).toBeDisabled()

    fireEvent.change(screen.getByLabelText('Low (bass): 0 dB'), { target: { value: '6' } })
    expect(apply).toBeEnabled()

    await user.click(screen.getByRole('button', { name: 'Ten separate bands' }))
    expect(screen.getByLabelText('31 Hz: +6 dB')).toBeInTheDocument()
  })

  it('says in words where the fades will be', async () => {
    const user = userEvent.setup()
    open('/clips/c1/edit', clip())
    await user.click(await screen.findByRole('button', { name: 'Fade' }))
    expect(screen.getByTestId('fade-explain')).toHaveTextContent(
      /louder from 0 to 1 s\. It gets quieter from \d+(\.\d)? to \d+/,
    )
  })
})

describe('leaving a category', () => {
  it('hides the numbers of its tool, and the chip brings both back', async () => {
    const user = userEvent.setup()
    open('/clips/c1/edit', clip())
    await user.click(await screen.findByRole('tab', { name: 'Effects' }))
    await user.click(screen.getByRole('button', { name: 'Loop' }))
    expect(screen.getByLabelText('Played 2 times')).toBeInTheDocument()

    await user.click(screen.getByRole('tab', { name: 'Sounds' }))
    expect(screen.queryByLabelText('Played 2 times')).not.toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: 'Edit Loop' }))
    expect(screen.getByRole('tab', { name: 'Effects', selected: true })).toBeInTheDocument()
    expect(screen.getByLabelText('Played 2 times')).toBeInTheDocument()
  })
})

describe('leaving a category, for every tool', () => {
  const tools = [
    ['Cut and level', 'Trim'],
    ['Cut and level', 'Fade'],
    ['Cut and level', 'Volume'],
    ['Cut and level', 'Normalize'],
    ['Tone', 'Speed'],
    ['Tone', 'Pitch'],
    ['Tone', 'Equaliser'],
    ['Effects', 'Echo'],
    ['Effects', 'Chorus'],
    ['Cut and level', 'Noise gate'],
    ['Cut and level', 'Clean noise'],
    ['Cut and level', 'Compressor'],
    ['Effects', 'Reverse'],
    ['Effects', 'Loop'],
  ]

  it.each(tools)('%s: nothing of %s stays when another category is opened', async (category, tool) => {
    const user = userEvent.setup()
    open('/clips/c1/edit', clip())
    await user.click(await screen.findByRole('tab', { name: category }))
    await user.click(screen.getByRole('button', { name: tool }))
    expect(screen.getByTestId('tool-detail')).toBeInTheDocument()

    await user.click(screen.getByRole('tab', { name: 'Sounds' }))

    expect(screen.queryByTestId('tool-detail')).not.toBeInTheDocument()
    expect(screen.queryByRole('slider', { name: /dB|semitones|times|Speed|Strength|Repeats/ })).toBeNull()
  })
})

describe('hearing the edit first', () => {
  const clipWithSound = () => open('/clips/c1/edit', clip())

  it('offers nothing until a tool is chosen, then plays a preview that a change throws away', async () => {
    globalThis.URL.createObjectURL = vi.fn(() => 'blob:preview')
    globalThis.URL.revokeObjectURL = vi.fn()
    const user = userEvent.setup()
    clipWithSound()
    await screen.findByTestId('wave')
    expect(screen.queryByRole('button', { name: 'Preview' })).not.toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: 'Fade' }))
    await user.click(screen.getByRole('button', { name: 'Preview' }))
    expect(await screen.findByLabelText('Hear it first', { selector: 'audio' })).toHaveAttribute(
      'src',
      'blob:preview',
    )

    await user.click(screen.getByRole('button', { name: 'Volume' }))
    expect(screen.queryByLabelText('Hear it first', { selector: 'audio' })).not.toBeInTheDocument()
  })

  it('is switched off, with the reason, when a tool cannot be imitated', async () => {
    const user = userEvent.setup()
    clipWithSound()
    await screen.findByTestId('wave')
    await user.click(screen.getByRole('button', { name: 'Normalize' }))
    expect(screen.getByRole('button', { name: 'Preview' })).toBeDisabled()
    expect(screen.getByText('No preview with Normalize: the browser cannot imitate it.')).toBeInTheDocument()
  })
})

describe('the ready-made effects on the screen', () => {
  it('sends each with the chosen strength, in the server order', async () => {
    const user = userEvent.setup()
    let body: unknown
    open('/clips/c1/edit', clip())
    server.use(
      http.post(`${URL}/clips/c1/edits`, async ({ request }) => {
        body = await request.json()
        return HttpResponse.json(clip({ state: 'QUEUED' }), { status: 202 })
      }),
    )
    await user.click(await screen.findByRole('button', { name: 'Compressor' }))
    await user.click(screen.getByRole('button', { name: 'Strong' }))
    await user.click(screen.getByRole('button', { name: 'Noise gate' }))
    await user.click(screen.getByRole('tab', { name: 'Effects' }))
    await user.click(screen.getByRole('button', { name: 'Chorus' }))
    await user.click(screen.getByRole('button', { name: 'Gentle' }))

    await user.click(screen.getByRole('button', { name: 'Apply the edits' }))

    await waitFor(() =>
      expect(body).toEqual({
        ops: [
          { type: 'NOISE_GATE', level: 'MEDIUM' },
          { type: 'COMPRESSOR', level: 'STRONG' },
          { type: 'CHORUS', level: 'LIGHT' },
        ],
      }),
    )
  })
})

describe('cleaning noise', () => {
  it('sends the strongest level by default and switches the preview off', async () => {
    const user = userEvent.setup()
    let body: unknown
    open('/clips/c1/edit', clip())
    server.use(
      http.post(`${URL}/clips/c1/edits`, async ({ request }) => {
        body = await request.json()
        return HttpResponse.json(clip({ state: 'QUEUED' }), { status: 202 })
      }),
    )
    await user.click(await screen.findByRole('button', { name: 'Clean noise' }))
    expect(screen.getByRole('button', { name: 'Preview' })).toBeDisabled()

    await user.click(screen.getByRole('button', { name: 'Apply the edits' }))

    await waitFor(() => expect(body).toEqual({ ops: [{ type: 'DENOISE', level: 'STRONG' }] }))
  })
})
