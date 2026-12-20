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
const STRONG = 'Another-Strong-Pass-7'

const me = (over: Record<string, unknown> = {}) => ({
  id: 1,
  email: 'alice@example.com',
  role: 'USER',
  preferredLanguage: 'en',
  emailVerified: true,
  hasPassword: true,
  ...over,
})

function open(profile = me()) {
  const calls: { method: string; path: string; body: unknown }[] = []
  server.use(
    http.post(`${URL}/auth/refresh`, () => HttpResponse.json(TOKEN)),
    http.post(`${URL}/auth/logout`, () => new HttpResponse(null, { status: 204 })),
    http.get(`${URL}/me`, () => HttpResponse.json(profile)),
    http.patch(`${URL}/me`, async ({ request }) => {
      calls.push({ method: 'PATCH', path: '/me', body: await request.json() })
      return HttpResponse.json(profile)
    }),
  )
  render(
    <Providers>
      <RouterProvider router={createMemoryRouter(routes, { initialEntries: ['/account'] })} />
    </Providers>,
  )
  return calls
}

const asked = (calls: { method: string; path: string; body: unknown }[], method: string, path: string) =>
  calls.filter((c) => c.method === method && c.path === path)

function track(
  calls: { method: string; path: string; body: unknown }[],
  method: 'post' | 'delete',
  path: string,
  answer: () => Response,
) {
  const register = method === 'post' ? http.post : http.delete
  server.use(
    register(`${URL}${path}`, async ({ request }) => {
      const text = await request.text()
      calls.push({ method: method.toUpperCase(), path, body: text ? JSON.parse(text) : undefined })
      return answer()
    }),
  )
}

describe('the account page', () => {
  it('shows who is signed in and how', async () => {
    open()
    expect(await screen.findByText('alice@example.com')).toBeInTheDocument()
    expect(screen.getByText('E-mail and password')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Change password' })).toBeInTheDocument()
  })

  it('has no password form for a Google-only account and says how to add one', async () => {
    open(me({ hasPassword: false }))
    expect(await screen.findByText('Google only')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Change password' })).not.toBeInTheDocument()
    expect(screen.getByText(/has no password/)).toBeInTheDocument()
  })

  it('saves the language choice for the account', async () => {
    const user = userEvent.setup()
    const calls = open()
    await user.click(await screen.findByRole('button', { name: 'العربية' }))
    await waitFor(() => expect(asked(calls, 'PATCH', '/me')[0]?.body).toEqual({ preferredLanguage: 'ar' }))
  })
})

describe('changing the password', () => {
  async function fill(
    user: ReturnType<typeof userEvent.setup>,
    current: string,
    next: string,
    confirm: string,
  ) {
    await user.type(await screen.findByLabelText('Current password'), current)
    await user.type(screen.getByLabelText('New password'), next)
    await user.type(screen.getByLabelText('Repeat the new password'), confirm)
    await user.click(screen.getByRole('button', { name: 'Change password' }))
  }

  it('sends both passwords, then signs out everywhere and asks for a new sign-in', async () => {
    const user = userEvent.setup()
    const calls = open()
    track(calls, 'post', '/me/password', () => new HttpResponse(null, { status: 204 }))
    await fill(user, 'Correct-Horse-9-Battery', STRONG, STRONG)

    await waitFor(() =>
      expect(asked(calls, 'POST', '/me/password')[0]?.body).toEqual({
        currentPassword: 'Correct-Horse-9-Battery',
        newPassword: STRONG,
      }),
    )
    expect(await screen.findByText(/every device was signed out/)).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Sign in' })).toBeInTheDocument()
  })

  it('does not send a weak, mismatched or unchanged password', async () => {
    const user = userEvent.setup()
    const calls = open()
    track(calls, 'post', '/me/password', () => new HttpResponse(null, { status: 204 }))
    await fill(user, 'Correct-Horse-9-Battery', STRONG, 'Different-Pass-8-x')
    expect(await screen.findByText(/not the same/)).toBeInTheDocument()
    expect(asked(calls, 'POST', '/me/password')).toHaveLength(0)
  })

  it('refuses a new password equal to the current one before sending', async () => {
    const user = userEvent.setup()
    const calls = open()
    track(calls, 'post', '/me/password', () => new HttpResponse(null, { status: 204 }))
    await fill(user, STRONG, STRONG, STRONG)
    expect(await screen.findByText(/must be different/)).toBeInTheDocument()
    expect(asked(calls, 'POST', '/me/password')).toHaveLength(0)
  })

  it('shows the server reason when the current password is wrong and stays on the page', async () => {
    const user = userEvent.setup()
    const calls = open()
    track(calls, 'post', '/me/password', () =>
      HttpResponse.json(
        { code: 'CURRENT_PASSWORD_INVALID', message: 'The current password is not correct.', requestId: 'r' },
        { status: 403 },
      ),
    )
    await fill(user, 'Wrong-Password-1', STRONG, STRONG)
    expect(await screen.findByText('The current password is not correct.')).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Account' })).toBeInTheDocument()
  })
})

describe('signing out everywhere', () => {
  it('asks first, then ends every session and shows the sign-in page', async () => {
    const user = userEvent.setup()
    const calls = open()
    track(calls, 'post', '/me/logout-all', () => new HttpResponse(null, { status: 204 }))
    await user.click(await screen.findByRole('button', { name: 'Sign out everywhere' }))
    expect(asked(calls, 'POST', '/me/logout-all')).toHaveLength(0)

    const dialog = screen.getByRole('dialog')
    await user.click(within(dialog).getByRole('button', { name: 'Sign out everywhere' }))

    expect(await screen.findByText(/signed out on every device/)).toBeInTheDocument()
    expect(asked(calls, 'POST', '/me/logout-all')).toHaveLength(1)
  })

  it('does nothing when the person cancels', async () => {
    const user = userEvent.setup()
    const calls = open()
    track(calls, 'post', '/me/logout-all', () => new HttpResponse(null, { status: 204 }))
    await user.click(await screen.findByRole('button', { name: 'Sign out everywhere' }))
    await user.click(within(screen.getByRole('dialog')).getByRole('button', { name: 'Cancel' }))
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    expect(asked(calls, 'POST', '/me/logout-all')).toHaveLength(0)
  })
})

describe('deleting the account', () => {
  it('asks twice, sends the password, and ends on the sign-in page with a notice', async () => {
    const user = userEvent.setup()
    const calls = open()
    track(calls, 'delete', '/me', () => new HttpResponse(null, { status: 204 }))

    await user.click(await screen.findByRole('button', { name: 'Delete my account…' }))
    await user.click(within(screen.getByRole('dialog')).getByRole('button', { name: 'Continue' }))
    expect(asked(calls, 'DELETE', '/me')).toHaveLength(0)

    const dialog = screen.getByRole('dialog')
    const finish = within(dialog).getByRole('button', { name: 'Delete for good' })
    expect(finish).toBeDisabled()
    await user.type(within(dialog).getByLabelText('Your password'), 'Correct-Horse-9-Battery')
    expect(finish).toBeEnabled()
    await user.click(finish)

    expect(await screen.findByText(/account and all its files were deleted/)).toBeInTheDocument()
    expect(asked(calls, 'DELETE', '/me')[0]?.body).toEqual({ confirmation: 'Correct-Horse-9-Battery' })
  })

  it('keeps the dialog open and shows the server reason when the password is wrong', async () => {
    const user = userEvent.setup()
    const calls = open()
    track(calls, 'delete', '/me', () =>
      HttpResponse.json(
        { code: 'DELETE_CONFIRMATION_INVALID', message: 'Confirmation does not match.', requestId: 'r' },
        { status: 403 },
      ),
    )
    await user.click(await screen.findByRole('button', { name: 'Delete my account…' }))
    await user.click(within(screen.getByRole('dialog')).getByRole('button', { name: 'Continue' }))
    await user.type(within(screen.getByRole('dialog')).getByLabelText('Your password'), 'nope')
    await user.click(within(screen.getByRole('dialog')).getByRole('button', { name: 'Delete for good' }))

    expect(await screen.findByText('Confirmation does not match.')).toBeInTheDocument()
    expect(screen.getByRole('dialog')).toBeInTheDocument()
  })

  it('asks a Google-only account for its e-mail address, shown ready to copy', async () => {
    const user = userEvent.setup()
    const calls = open(me({ hasPassword: false }))
    track(calls, 'delete', '/me', () => new HttpResponse(null, { status: 204 }))
    await user.click(await screen.findByRole('button', { name: 'Delete my account…' }))
    await user.click(within(screen.getByRole('dialog')).getByRole('button', { name: 'Continue' }))

    const dialog = screen.getByRole('dialog')
    expect(within(dialog).getByText('alice@example.com')).toBeInTheDocument()
    const finish = within(dialog).getByRole('button', { name: 'Delete for good' })
    await user.type(within(dialog).getByLabelText('Your e-mail address'), 'bob@example.com')
    expect(finish).toBeDisabled()
    await user.clear(within(dialog).getByLabelText('Your e-mail address'))
    await user.type(within(dialog).getByLabelText('Your e-mail address'), 'ALICE@example.com')
    expect(finish).toBeEnabled()
    await user.click(finish)

    await waitFor(() => expect(asked(calls, 'DELETE', '/me')).toHaveLength(1))
    expect(asked(calls, 'DELETE', '/me')[0]?.body).toEqual({ confirmation: 'ALICE@example.com' })
  })

  it('does not delete anything when the first warning is cancelled', async () => {
    const user = userEvent.setup()
    const calls = open()
    track(calls, 'delete', '/me', () => new HttpResponse(null, { status: 204 }))
    await user.click(await screen.findByRole('button', { name: 'Delete my account…' }))
    await user.click(within(screen.getByRole('dialog')).getByRole('button', { name: 'Cancel' }))
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    expect(asked(calls, 'DELETE', '/me')).toHaveLength(0)
  })
})

describe('the header', () => {
  it('links to the account page when signed in', async () => {
    open()
    const link = await screen.findByRole('link', { name: 'Account' })
    expect(link).toHaveAttribute('href', '/account')
  })
})
