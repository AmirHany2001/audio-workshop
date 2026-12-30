import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { describe, expect, it } from 'vitest'
import { server } from '../test/server'
import { Providers } from './Providers'
import { routes } from './routes'

const URL = 'http://localhost/api/v1'
const TOKEN = { accessToken: 'access-1', tokenType: 'Bearer', expiresIn: 900 }

type Call = { method: string; path: string; body: unknown }

const person = (over: Record<string, unknown> = {}) => ({
  id: 7,
  email: 'bob@example.com',
  role: 'USER',
  status: 'ACTIVE',
  suspendedUntil: null,
  hasPassword: true,
  hasGoogle: false,
  emailVerified: true,
  createdAt: '2026-11-01T10:00:00Z',
  lastActiveAt: '2026-12-10T10:00:00Z',
  clipCount: 3,
  usedBytes: 5 * 1024 * 1024,
  maxClipsOverride: null,
  maxStorageMbOverride: null,
  dailySplitsOverride: null,
  dailyCharsOverride: null,
  dailyMelodiesOverride: null,
  ...over,
})

const pageOf = <T,>(items: T[]) => ({
  items,
  page: 0,
  size: 20,
  total: items.length,
  defaults: { maxClips: 10, maxStorageMb: 100, dailySplits: 5, dailyChars: 10000, dailyMelodies: 5 },
})

function open(options: { role?: 'USER' | 'ADMIN'; users?: unknown[]; path?: string } = {}) {
  const { role = 'ADMIN', users = [person()], path = '/admin' } = options
  const calls: Call[] = []
  server.use(
    http.post(`${URL}/auth/refresh`, () => HttpResponse.json(TOKEN)),
    http.get(`${URL}/me`, () =>
      HttpResponse.json({
        id: 1,
        email: 'root@example.com',
        role,
        preferredLanguage: 'en',
        emailVerified: true,
        hasPassword: true,
      }),
    ),
    http.get(`${URL}/clips`, () =>
      HttpResponse.json({ clips: [], quota: { clipsUsed: 0, clipsMax: 10, bytesUsed: 0, bytesMax: 1000 } }),
    ),
    http.get(`${URL}/admin/users`, ({ request }) => {
      calls.push({
        method: 'GET',
        path: `/admin/users${new globalThis.URL(request.url).search}`,
        body: undefined,
      })
      return HttpResponse.json(pageOf(users))
    }),
  )
  render(
    <Providers>
      <RouterProvider router={createMemoryRouter(routes, { initialEntries: [path] })} />
    </Providers>,
  )
  return calls
}

function answer(
  calls: Call[],
  method: 'post' | 'delete',
  path: string,
  response: () => Response = () => new HttpResponse(null, { status: 204 }),
) {
  const register = method === 'post' ? http.post : http.delete
  server.use(
    register(`${URL}${path}`, async ({ request }) => {
      const text = await request.text()
      calls.push({ method: method.toUpperCase(), path, body: text ? JSON.parse(text) : undefined })
      return response()
    }),
  )
}

const refused = (code: string, message: string, status: number) => () =>
  HttpResponse.json({ code, message, requestId: 'r' }, { status })

const sent = (calls: Call[], method: string, path: string) =>
  calls.filter((c) => c.method === method && c.path === path)

describe('who sees the admin page', () => {
  it('sends an ordinary person away and shows no admin link', async () => {
    open({ role: 'USER' })
    expect(await screen.findByRole('heading', { name: 'My clips' })).toBeInTheDocument()
    expect(screen.queryByRole('link', { name: 'Admin' })).not.toBeInTheDocument()
    expect(screen.queryByRole('heading', { name: 'Admin' })).not.toBeInTheDocument()
  })

  it('shows the administrator a link in the header and the accounts list', async () => {
    open()
    expect(await screen.findByRole('heading', { name: 'Admin' })).toBeInTheDocument()
    expect(await screen.findByRole('link', { name: 'Admin' })).toHaveAttribute('href', '/admin')
  })
})

describe('the accounts list', () => {
  it('shows counts and size, and offers only the limits on an administrator row', async () => {
    open({
      users: [person(), person({ id: 2, email: 'root@example.com', role: 'ADMIN' })],
    })
    const bob = await screen.findByRole('article', { name: 'bob@example.com' })
    expect(within(bob).getByText('Clips: 3')).toBeInTheDocument()
    expect(within(bob).getByText('5 MB')).toBeInTheDocument()
    expect(within(bob).getByRole('button', { name: 'Send password link' })).toBeInTheDocument()

    const root = screen.getByRole('article', { name: 'root@example.com' })
    expect(
      within(root)
        .getAllByRole('button')
        .map((b) => b.textContent),
    ).toEqual(['Limits…'])
  })

  it('marks an unconfirmed address, a suspension and a ban', async () => {
    open({
      users: [
        person({ id: 3, email: 'new@example.com', emailVerified: false }),
        person({
          id: 4,
          email: 'sus@example.com',
          status: 'SUSPENDED',
          suspendedUntil: '2027-01-15T00:00:00Z',
        }),
        person({ id: 5, email: 'ban@example.com', status: 'BANNED' }),
      ],
    })
    const unconfirmed = await screen.findByRole('article', { name: 'new@example.com' })
    expect(within(unconfirmed).getByText('E-mail not confirmed')).toBeInTheDocument()
    expect(within(unconfirmed).getByRole('button', { name: 'Send confirmation again' })).toBeInTheDocument()

    const suspended = screen.getByRole('article', { name: 'sus@example.com' })
    expect(within(suspended).getByText(/Suspended until/)).toBeInTheDocument()
    expect(within(suspended).getByRole('button', { name: 'Lift suspension' })).toBeInTheDocument()

    const banned = screen.getByRole('article', { name: 'ban@example.com' })
    expect(within(banned).getByText('Banned')).toBeInTheDocument()
    expect(within(banned).queryByRole('button', { name: 'Ban…' })).not.toBeInTheDocument()
  })

  it('searches by e-mail', async () => {
    const user = userEvent.setup()
    const calls = open()
    await screen.findByRole('article', { name: 'bob@example.com' })
    await user.type(screen.getByLabelText('Search by e-mail'), 'bob')
    await user.click(screen.getByRole('button', { name: 'Search' }))
    await waitFor(() => expect(calls.some((c) => c.path.includes('q=bob'))).toBe(true))
  })
})

describe('actions on an account', () => {
  it('queues the password link without asking for a password', async () => {
    const user = userEvent.setup()
    const calls = open()
    answer(calls, 'post', '/admin/users/7/password-reset')
    await user.click(await screen.findByRole('button', { name: 'Send password link' }))
    expect(await screen.findByText(/link to choose a new password was queued/)).toBeInTheDocument()
    expect(sent(calls, 'POST', '/admin/users/7/password-reset')).toHaveLength(1)
    expect(sent(calls, 'POST', '/admin/users/7/password-reset')[0]?.body).toBeUndefined()
  })

  it('shows the server reason when the mail was sent a moment ago', async () => {
    const user = userEvent.setup()
    const calls = open()
    answer(
      calls,
      'post',
      '/admin/users/7/password-reset',
      refused('MAIL_RECENTLY_SENT', 'Wait a few minutes.', 429),
    )
    await user.click(await screen.findByRole('button', { name: 'Send password link' }))
    expect(await screen.findByText('Wait a few minutes.')).toBeInTheDocument()
  })

  it('suspends for the chosen number of days with a reason', async () => {
    const user = userEvent.setup()
    const calls = open()
    answer(calls, 'post', '/admin/users/7/suspend')
    await user.click(await screen.findByRole('button', { name: 'Suspend…' }))
    const dialog = screen.getByRole('dialog')
    await user.selectOptions(within(dialog).getByLabelText('For how long'), '7')
    await user.type(within(dialog).getByLabelText('Reason (only you see it)'), 'spam')
    await user.click(within(dialog).getByRole('button', { name: 'Suspend' }))

    expect(await screen.findByText(/suspended and signed out everywhere/)).toBeInTheDocument()
    expect(sent(calls, 'POST', '/admin/users/7/suspend')[0]?.body).toEqual({ days: 7, reason: 'spam' })
  })

  it('bans the address after a warning', async () => {
    const user = userEvent.setup()
    const calls = open()
    answer(calls, 'post', '/admin/bans')
    await user.click(await screen.findByRole('button', { name: 'Ban…' }))
    expect(sent(calls, 'POST', '/admin/bans')).toHaveLength(0)
    await user.click(within(screen.getByRole('dialog')).getByRole('button', { name: 'Ban' }))

    expect(await screen.findByText(/address was banned/)).toBeInTheDocument()
    expect(sent(calls, 'POST', '/admin/bans')[0]?.body).toEqual({ email: 'bob@example.com' })
  })

  it('deletes only after the address is typed, case aside', async () => {
    const user = userEvent.setup()
    const calls = open()
    answer(calls, 'delete', '/admin/users/7')
    await user.click(await screen.findByRole('button', { name: 'Delete…' }))
    const dialog = screen.getByRole('dialog')
    const confirm = within(dialog).getByRole('button', { name: 'Delete for good' })
    expect(confirm).toBeDisabled()
    await user.type(within(dialog).getByLabelText('Type the e-mail address to confirm'), 'someone@else.com')
    expect(confirm).toBeDisabled()
    await user.clear(within(dialog).getByLabelText('Type the e-mail address to confirm'))
    await user.type(within(dialog).getByLabelText('Type the e-mail address to confirm'), 'BOB@example.com')
    expect(confirm).toBeEnabled()
    await user.click(confirm)

    expect(await screen.findByText(/account and its files were deleted/)).toBeInTheDocument()
    expect(sent(calls, 'DELETE', '/admin/users/7')[0]?.body).toEqual({ confirmEmail: 'BOB@example.com' })
  })

  it('keeps the dialog open and shows the reason when the server refuses', async () => {
    const user = userEvent.setup()
    const calls = open()
    answer(
      calls,
      'post',
      '/admin/users/7/suspend',
      refused('ADMIN_TARGET_FORBIDDEN', 'Not allowed here.', 403),
    )
    await user.click(await screen.findByRole('button', { name: 'Suspend…' }))
    await user.click(within(screen.getByRole('dialog')).getByRole('button', { name: 'Suspend' }))
    expect(await within(screen.getByRole('dialog')).findByText('Not allowed here.')).toBeInTheDocument()
  })

  it('lifts a suspension at once', async () => {
    const user = userEvent.setup()
    const calls = open({ users: [person({ status: 'SUSPENDED', suspendedUntil: '2027-01-15T00:00:00Z' })] })
    answer(calls, 'post', '/admin/users/7/unsuspend')
    await user.click(await screen.findByRole('button', { name: 'Lift suspension' }))
    expect(await screen.findByText('The suspension was lifted.')).toBeInTheDocument()
    expect(sent(calls, 'POST', '/admin/users/7/unsuspend')).toHaveLength(1)
  })
})

describe('invite codes', () => {
  const invite = (over: Record<string, unknown> = {}) => ({
    id: 1,
    note: 'for Ahmed',
    maxUses: 2,
    usedCount: 1,
    expiresAt: null,
    revokedAt: null,
    createdAt: '2026-12-01T10:00:00Z',
    state: 'ACTIVE',
    usedBy: ['ahmed@example.com'],
    ...over,
  })

  async function openInvites(items: unknown[]) {
    const user = userEvent.setup()
    const calls = open()
    server.use(http.get(`${URL}/admin/invite-codes`, () => HttpResponse.json(items)))
    await user.click(await screen.findByRole('tab', { name: 'Invites' }))
    return { user, calls }
  }

  it('lists each code with its note, uses and who used it', async () => {
    await openInvites([invite()])
    const card = await screen.findByRole('article', { name: 'for Ahmed' })
    expect(within(card).getByText('Used 1 of 2')).toBeInTheDocument()
    expect(within(card).getByText(/ahmed@example.com/)).toBeInTheDocument()
    expect(within(card).getByText('Active')).toBeInTheDocument()
  })

  it('creates a code with a note and shows it once', async () => {
    const { user, calls } = await openInvites([])
    answer(calls, 'post', '/admin/invite-codes', () =>
      HttpResponse.json({ code: 'K7QM-4XD9-TR2W', maxUses: 3, expiresAt: null }, { status: 201 }),
    )
    await screen.findByText('No invite codes yet.')
    await user.clear(screen.getByLabelText('How many people can use it'))
    await user.type(screen.getByLabelText('How many people can use it'), '3')
    await user.type(screen.getByLabelText('Who is it for (note)'), 'for Sara')
    await user.click(screen.getByRole('button', { name: 'Create code' }))

    expect(await screen.findByText('K7QM-4XD9-TR2W')).toBeInTheDocument()
    expect(sent(calls, 'POST', '/admin/invite-codes')[0]?.body).toEqual({ maxUses: 3, note: 'for Sara' })
  })

  it('revokes only after confirming, and only an active code has the button', async () => {
    const { user, calls } = await openInvites([invite(), invite({ id: 2, note: 'old', state: 'REVOKED' })])
    answer(calls, 'post', '/admin/invite-codes/1/revoke')
    const old = await screen.findByRole('article', { name: 'old' })
    expect(within(old).queryByRole('button', { name: 'Revoke' })).not.toBeInTheDocument()

    await user.click(
      within(screen.getByRole('article', { name: 'for Ahmed' })).getByRole('button', { name: 'Revoke' }),
    )
    expect(sent(calls, 'POST', '/admin/invite-codes/1/revoke')).toHaveLength(0)
    await user.click(within(screen.getByRole('dialog')).getByRole('button', { name: 'Revoke' }))
    await waitFor(() => expect(sent(calls, 'POST', '/admin/invite-codes/1/revoke')).toHaveLength(1))
  })
})

describe('bans and the log', () => {
  it('bans an address that has no account, and lifts a ban', async () => {
    const user = userEvent.setup()
    const calls = open()
    server.use(
      http.get(`${URL}/admin/bans`, () =>
        HttpResponse.json([
          { id: 9, email: 'spam@example.com', reason: 'abuse', createdAt: '2026-12-01T10:00:00Z' },
        ]),
      ),
    )
    answer(calls, 'post', '/admin/bans')
    answer(calls, 'post', '/admin/bans/9/remove')
    await user.click(await screen.findByRole('tab', { name: 'Bans' }))
    const entry = await screen.findByRole('article', { name: 'spam@example.com' })
    expect(within(entry).getByText(/abuse/)).toBeInTheDocument()

    await user.type(screen.getByLabelText('E-mail address'), 'troll@example.com')
    await user.click(screen.getByRole('button', { name: 'Ban address' }))
    await waitFor(() =>
      expect(sent(calls, 'POST', '/admin/bans')[0]?.body).toEqual({ email: 'troll@example.com' }),
    )

    await user.click(within(entry).getByRole('button', { name: 'Lift ban' }))
    await waitFor(() => expect(sent(calls, 'POST', '/admin/bans/9/remove')).toHaveLength(1))
  })

  it('shows the log with readable action names', async () => {
    const user = userEvent.setup()
    open()
    server.use(
      http.get(`${URL}/admin/audit`, () =>
        HttpResponse.json(
          pageOf([
            {
              id: 1,
              action: 'SUSPEND',
              targetUserId: 7,
              targetEmail: 'bob@example.com',
              reason: '7 days: spam',
              createdAt: '2026-12-10T10:00:00Z',
              adminEmail: 'root@example.com',
            },
          ]),
        ),
      ),
    )
    await user.click(await screen.findByRole('tab', { name: 'Log' }))
    expect(await screen.findByText('Suspended')).toBeInTheDocument()
    expect(screen.getByText('bob@example.com')).toBeInTheDocument()
    expect(screen.getByText('7 days: spam')).toBeInTheDocument()
  })
})

describe('the limits of one account', () => {
  it('saves only the numbers that were typed; an empty box means the default', async () => {
    const user = userEvent.setup()
    const calls = open({ users: [person({ maxClipsOverride: 20 })] })
    answer(calls, 'post', '/admin/users/7/limits')

    await user.click(await screen.findByRole('button', { name: 'Limits…' }))
    const clips = screen.getByRole('textbox', { name: /Saved clips/ })
    expect(clips).toHaveValue('20')
    await user.clear(clips)
    await user.type(screen.getByRole('textbox', { name: /Splits per day/ }), '0')
    await user.click(screen.getByRole('button', { name: 'Save' }))

    expect(await screen.findByText('The limits were saved.')).toBeInTheDocument()
    expect(sent(calls, 'POST', '/admin/users/7/limits')[0]?.body).toEqual({
      maxClips: null,
      maxStorageMb: null,
      dailySplits: 0,
      dailyChars: null,
      dailyMelodies: null,
    })
  })

  it('does not let a number outside the range be sent', async () => {
    const user = userEvent.setup()
    open()

    await user.click(await screen.findByRole('button', { name: 'Limits…' }))
    await user.type(screen.getByRole('textbox', { name: /Storage in MB/ }), '5')

    expect(screen.getByRole('button', { name: 'Save' })).toBeDisabled()
  })
})
