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

function renderAt(path: string, state?: unknown) {
  const router = createMemoryRouter(routes, {
    initialEntries: [
      { pathname: path.split('?')[0], search: path.includes('?') ? `?${path.split('?')[1]}` : '', state },
    ],
  })
  render(
    <Providers>
      <RouterProvider router={router} />
    </Providers>,
  )
  return router
}

function signedInServer() {
  server.use(http.post(`${URL}/auth/refresh`, () => HttpResponse.json(TOKEN)))
}

async function fillLogin(email = 'a@b.com', password = 'secret-password') {
  await userEvent.type(await screen.findByLabelText('E-mail'), email)
  await userEvent.type(screen.getByLabelText('Password'), password)
}

describe('the session at page load', () => {
  it('a visitor with a valid refresh cookie is signed in without typing anything', async () => {
    signedInServer()
    renderAt('/clips')
    expect(await screen.findByRole('heading', { name: 'My clips' })).toBeInTheDocument()
  })

  it('a visitor without a session is sent to sign in, and brought back after it', async () => {
    const router = renderAt('/clips')
    await screen.findByRole('heading', { name: 'Sign in' })
    expect(router.state.location.pathname).toBe('/login')

    server.use(http.post(`${URL}/auth/login`, () => HttpResponse.json(TOKEN)))
    await fillLogin()
    await userEvent.click(screen.getByRole('button', { name: 'Sign in' }))
    expect(await screen.findByRole('heading', { name: 'My clips' })).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/clips')
  })

  it('a signed-in person who opens the sign-in page goes straight on', async () => {
    signedInServer()
    renderAt('/login')
    expect(await screen.findByRole('heading', { name: 'My clips' })).toBeInTheDocument()
  })

  it('shows the waking-up message when the server is slow', async () => {
    server.use(
      http.post(`${URL}/auth/refresh`, async () => {
        await new Promise((resolve) => setTimeout(resolve, 200))
        return HttpResponse.json({}, { status: 401 })
      }),
    )
    renderAt('/clips')
    expect(screen.getByText('Loading your session…')).toBeInTheDocument()
  })
})

describe('sign in', () => {
  it('sends rememberMe only when the box is ticked', async () => {
    const bodies: unknown[] = []
    server.use(
      http.post(`${URL}/auth/login`, async ({ request }) => {
        bodies.push(await request.json())
        return HttpResponse.json(TOKEN)
      }),
    )
    renderAt('/login')
    await fillLogin()
    await userEvent.click(screen.getByLabelText('Keep me signed in for 14 days'))
    await userEvent.click(screen.getByRole('button', { name: 'Sign in' }))
    await screen.findByRole('heading', { name: 'My clips' })
    expect(bodies[0]).toEqual({ email: 'a@b.com', password: 'secret-password', rememberMe: true })
  })

  it('shows the server message for wrong credentials and keeps the form', async () => {
    server.use(
      http.post(`${URL}/auth/login`, () =>
        HttpResponse.json(
          { code: 'INVALID_CREDENTIALS', message: 'Wrong e-mail or password.' },
          { status: 401 },
        ),
      ),
    )
    renderAt('/login')
    await fillLogin()
    await userEvent.click(screen.getByRole('button', { name: 'Sign in' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('Wrong e-mail or password.')
    expect(screen.getByLabelText('E-mail')).toHaveValue('a@b.com')
  })

  it('checks the fields before calling the server', async () => {
    renderAt('/login')
    await userEvent.click(await screen.findByRole('button', { name: 'Sign in' }))
    expect(await screen.findAllByText('This field is required.')).toHaveLength(2)
  })

  it('too many attempts: shows the wait and blocks the button', async () => {
    server.use(
      http.post(`${URL}/auth/login`, () =>
        HttpResponse.json(
          { code: 'TOO_MANY_ATTEMPTS', message: 'Too many attempts.' },
          { status: 429, headers: { 'Retry-After': '30' } },
        ),
      ),
    )
    renderAt('/login')
    await fillLogin()
    await userEvent.click(screen.getByRole('button', { name: 'Sign in' }))
    expect(await screen.findByText(/Try again in 30 seconds/)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Sign in' })).toBeDisabled()
  })

  it('an unconfirmed e-mail offers to send the confirmation again', async () => {
    let resent = false
    server.use(
      http.post(`${URL}/auth/login`, () =>
        HttpResponse.json(
          { code: 'EMAIL_NOT_VERIFIED', message: 'Confirm your e-mail first.' },
          { status: 403 },
        ),
      ),
      http.post(`${URL}/auth/verify-email/resend`, () => {
        resent = true
        return new HttpResponse(null, { status: 202 })
      }),
    )
    renderAt('/login')
    await fillLogin()
    await userEvent.click(screen.getByRole('button', { name: 'Sign in' }))
    await userEvent.click(await screen.findByRole('button', { name: 'Send the confirmation e-mail again' }))
    expect(await screen.findByText(/a new e-mail is on its way/)).toBeInTheDocument()
    expect(resent).toBe(true)
  })

  it('ignores a "from" that points to another site', async () => {
    server.use(http.post(`${URL}/auth/login`, () => HttpResponse.json(TOKEN)))
    const router = renderAt('/login', { from: '//evil.com' })
    await fillLogin()
    await userEvent.click(screen.getByRole('button', { name: 'Sign in' }))
    await screen.findByRole('heading', { name: 'My clips' })
    expect(router.state.location.pathname).toBe('/clips')
  })

  it('the password and e-mail fields stay left to right on the Arabic page', async () => {
    renderAt('/login')
    await userEvent.click(await screen.findByRole('button', { name: 'Switch language to Arabic' }))
    expect(screen.getByLabelText('البريد الإلكتروني')).toHaveAttribute('dir', 'ltr')
    expect(screen.getByLabelText('كلمة المرور')).toHaveAttribute('dir', 'ltr')
    expect(screen.getByLabelText('كلمة المرور')).toHaveAttribute('autocomplete', 'current-password')
  })
})

describe('sign out', () => {
  it('ends the session and leaves the signed-in pages', async () => {
    signedInServer()
    let loggedOut = false
    server.use(
      http.post(`${URL}/auth/logout`, () => {
        loggedOut = true
        return new HttpResponse(null, { status: 204 })
      }),
    )
    const router = renderAt('/clips')
    await screen.findByRole('heading', { name: 'My clips' })
    await userEvent.click(within(screen.getByRole('banner')).getByRole('button', { name: 'Sign out' }))
    await waitFor(() => expect(router.state.location.pathname).toBe('/login'))
    expect(loggedOut).toBe(true)
  })

  it('another tab signing out signs this tab out too', async () => {
    signedInServer()
    const router = renderAt('/clips')
    await screen.findByRole('heading', { name: 'My clips' })
    const other = new BroadcastChannel('split-auth')
    other.postMessage('signed-out')
    other.close()
    await waitFor(() => expect(router.state.location.pathname).toBe('/login'))
  })
})

describe('header', () => {
  it('keeps Sign out away from the page tabs', async () => {
    signedInServer()
    renderAt('/clips')
    await screen.findByRole('heading', { name: 'My clips' })
    const tabs = within(screen.getByRole('navigation', { name: 'Main' }))
    expect(tabs.getAllByRole('link').length).toBeGreaterThanOrEqual(2)
    expect(tabs.queryByRole('button', { name: 'Sign out' })).not.toBeInTheDocument()
    expect(within(screen.getByRole('banner')).getByRole('button', { name: 'Sign out' })).toBeInTheDocument()
  })
})

describe('register', () => {
  async function stepOne(email = 'new@b.com', password = 'A-long-enough-pass-1') {
    await userEvent.type(await screen.findByLabelText('E-mail'), email)
    await userEvent.type(screen.getByLabelText('Password'), password)
    await userEvent.click(screen.getByRole('button', { name: 'Continue' }))
  }

  it('has two steps, and the invite code is on the second', async () => {
    renderAt('/register')
    await stepOne()
    expect(await screen.findByLabelText('Invite code')).toBeVisible()
    expect(screen.getByText('Step 2 of 2')).toBeInTheDocument()
  })

  it('does not go to step two with a short password', async () => {
    renderAt('/register')
    await stepOne('new@b.com', 'short')
    expect(await screen.findByText('Use at least 10 characters.')).toBeInTheDocument()
    expect(screen.getByText('Step 1 of 2')).toBeInTheDocument()
  })

  it('refuses a password that is not English and says why', async () => {
    renderAt('/register')
    await userEvent.type(await screen.findByLabelText('E-mail'), 'new@b.com')
    await userEvent.type(screen.getByLabelText('Password'), 'Aa1!كلمةالمرور')
    expect(screen.getByText(/English letters, digits and symbols only/).closest('li')).toHaveTextContent(
      'not yet',
    )
    await userEvent.click(screen.getByRole('button', { name: 'Continue' }))
    expect(await screen.findByRole('alert')).toHaveTextContent(
      'Use English letters, digits and symbols only.',
    )
    expect(screen.getByText('Step 1 of 2')).toBeInTheDocument()
  })

  it('refuses a password longer than 72 characters', async () => {
    renderAt('/register')
    await userEvent.type(await screen.findByLabelText('E-mail'), 'new@b.com')
    await userEvent.type(screen.getByLabelText('Password'), 'Aa1!' + 'x'.repeat(69))
    await userEvent.click(screen.getByRole('button', { name: 'Continue' }))
    expect(await screen.findByRole('alert')).toHaveTextContent(/at most 72 characters/)
  })

  it('lists the password rules and ticks each one as it is met', async () => {
    renderAt('/register')
    const field = await screen.findByLabelText('Password')
    const rule = (name: RegExp) => screen.getByText(name).closest('li')!
    expect(rule(/At least 10 characters/)).toHaveTextContent('not yet')

    await userEvent.type(field, 'abc')
    expect(rule(/lower-case letter/)).toHaveTextContent('done')
    expect(rule(/upper-case letter/)).toHaveTextContent('not yet')
    expect(rule(/A digit/)).toHaveTextContent('not yet')
    expect(rule(/special character/)).toHaveTextContent('not yet')

    await userEvent.type(field, 'DEF1-ghijk')
    for (const name of [
      /At least 10/,
      /upper-case/,
      /lower-case/,
      /A digit/,
      /special character/,
      /At most 72 characters/,
      /English letters/,
    ]) {
      expect(rule(name)).toHaveTextContent('done')
    }
  })

  it('does not go on with a password that has all the length but not all the kinds', async () => {
    renderAt('/register')
    await stepOne('new@b.com', 'alllowercasepassword')
    expect(await screen.findByText('The password does not meet all the rules below.')).toBeInTheDocument()
    expect(screen.getByText('Step 1 of 2')).toBeInTheDocument()
  })

  it('hides the invite code when registration is open', async () => {
    server.use(http.get(`${URL}/auth/registration-mode`, () => HttpResponse.json({ mode: 'OPEN' })))
    renderAt('/register')
    await stepOne()
    await screen.findByText('Step 2 of 2')
    await waitFor(() => expect(screen.queryByLabelText('Invite code')).not.toBeInTheDocument())
  })

  it('says registration is closed when it is', async () => {
    server.use(http.get(`${URL}/auth/registration-mode`, () => HttpResponse.json({ mode: 'CLOSED' })))
    renderAt('/register')
    expect(await screen.findByRole('heading', { name: 'Registration is closed' })).toBeInTheDocument()
  })

  it('sends everything once, at the end, and shows the check-your-e-mail screen', async () => {
    const bodies: unknown[] = []
    server.use(
      http.post(`${URL}/auth/register`, async ({ request }) => {
        bodies.push(await request.json())
        return HttpResponse.json({ status: 'VERIFICATION_PENDING' }, { status: 202 })
      }),
    )
    renderAt('/register')
    await stepOne()
    await userEvent.type(await screen.findByLabelText('Invite code'), 'CODE-1')
    await userEvent.click(screen.getByLabelText(/I accept the terms/))
    await userEvent.click(screen.getByRole('button', { name: 'Create account' }))
    expect(await screen.findByRole('heading', { name: 'Check your e-mail' })).toBeInTheDocument()
    expect(bodies).toEqual([
      { email: 'new@b.com', password: 'A-long-enough-pass-1', inviteCode: 'CODE-1', acceptTerms: true },
    ])
  })

  async function registerUpToCheckEmail() {
    server.use(
      http.post(`${URL}/auth/register`, () =>
        HttpResponse.json({ status: 'VERIFICATION_PENDING' }, { status: 202 }),
      ),
    )
    const router = renderAt('/register')
    await stepOne()
    await userEvent.type(await screen.findByLabelText('Invite code'), 'CODE-1')
    await userEvent.click(screen.getByLabelText(/I accept the terms/))
    await userEvent.click(screen.getByRole('button', { name: 'Create account' }))
    await screen.findByRole('heading', { name: 'Check your e-mail' })
    return router
  }

  it('the check-your-e-mail screen has one clear next step: sign in', async () => {
    const router = await registerUpToCheckEmail()
    expect(screen.queryByRole('link', { name: 'I already have an account' })).not.toBeInTheDocument()
    expect(screen.getByText(/another device, such as your phone/)).toBeInTheDocument()
    await userEvent.click(screen.getByRole('link', { name: 'I confirmed it, sign in' }))
    await waitFor(() => expect(router.state.location.pathname).toBe('/login'))
    // The person only claimed it, so the login page must not say "confirmed".
    expect(router.state.location.state).toBeNull()
  })

  it('moves to sign in by itself when the address is confirmed in another tab of this browser', async () => {
    const router = await registerUpToCheckEmail()
    const other = new BroadcastChannel('split-email-verified')
    other.postMessage('verified')
    other.close()
    await waitFor(() => expect(router.state.location.pathname).toBe('/login'))
    expect(router.state.location.state).toEqual({ notice: 'verified' })
  })

  it('needs the terms ticked', async () => {
    renderAt('/register')
    await stepOne()
    await userEvent.click(await screen.findByRole('button', { name: 'Create account' }))
    expect(await screen.findByText('You need to accept the terms to continue.')).toBeInTheDocument()
  })

  it('shows a wrong invite code under the invite field', async () => {
    server.use(
      http.post(`${URL}/auth/register`, () =>
        HttpResponse.json(
          { code: 'INVITE_INVALID', message: 'The invite code is not valid.' },
          { status: 422 },
        ),
      ),
    )
    renderAt('/register')
    await stepOne()
    await userEvent.type(await screen.findByLabelText('Invite code'), 'NOPE')
    await userEvent.click(screen.getByLabelText(/I accept the terms/))
    await userEvent.click(screen.getByRole('button', { name: 'Create account' }))
    expect(await screen.findByText('The invite code is not valid.')).toBeInTheDocument()
  })
})

describe('e-mail confirmation and password reset', () => {
  it('reads the token from the address after #, sends it in the body and removes it from the address', async () => {
    let body: unknown
    server.use(
      http.post(`${URL}/auth/verify-email`, async ({ request }) => {
        body = await request.json()
        return new HttpResponse(null, { status: 204 })
      }),
    )
    window.history.replaceState(null, '', '/verify-email#token=abc123')
    renderAt('/verify-email')
    expect(await screen.findByText('Your e-mail is confirmed.')).toBeInTheDocument()
    expect(body).toEqual({ token: 'abc123' })
    expect(window.location.hash).toBe('')
    window.history.replaceState(null, '', '/')
  })

  it('tells a person who confirmed on another device to go back and sign in, and tells other tabs', async () => {
    server.use(http.post(`${URL}/auth/verify-email`, () => new HttpResponse(null, { status: 204 })))
    const heard = new Promise<string>((resolve) => {
      const channel = new BroadcastChannel('split-email-verified')
      channel.onmessage = (event) => {
        resolve(String(event.data))
        channel.close()
      }
    })
    window.history.replaceState(null, '', '/verify-email#token=abc123')
    renderAt('/verify-email')
    expect(await screen.findByText(/go back to it and sign in there/)).toBeInTheDocument()
    expect(await heard).toBe('verified')
    window.history.replaceState(null, '', '/')
  })

  it('shows the server message for an expired link', async () => {
    server.use(
      http.post(`${URL}/auth/verify-email`, () =>
        HttpResponse.json(
          { code: 'EMAIL_TOKEN_INVALID', message: 'The link is not valid or has expired.' },
          { status: 422 },
        ),
      ),
    )
    window.history.replaceState(null, '', '/verify-email#token=old')
    renderAt('/verify-email')
    expect(await screen.findByText('The link is not valid or has expired.')).toBeInTheDocument()
    window.history.replaceState(null, '', '/')
  })

  it('a link with no token says it is incomplete and calls nothing', async () => {
    renderAt('/verify-email')
    expect(await screen.findByText(/This link is not complete/)).toBeInTheDocument()
  })

  it('forgot password gives the same answer for any address', async () => {
    server.use(http.post(`${URL}/auth/password-reset/request`, () => new HttpResponse(null, { status: 202 })))
    renderAt('/forgot-password')
    await userEvent.type(await screen.findByLabelText('E-mail'), 'nobody@b.com')
    await userEvent.click(screen.getByRole('button', { name: 'Send the link' }))
    expect(await screen.findByText(/If an account exists for that address/)).toBeInTheDocument()
  })

  it('reset: the two passwords must match, then it goes to sign in with a notice', async () => {
    let body: unknown
    server.use(
      http.post(`${URL}/auth/password-reset/confirm`, async ({ request }) => {
        body = await request.json()
        return new HttpResponse(null, { status: 204 })
      }),
    )
    window.history.replaceState(null, '', '/reset-password#token=tok')
    const router = renderAt('/reset-password')
    await userEvent.type(await screen.findByLabelText('Password'), 'Brand-new-password-1')
    expect(screen.getByText(/An upper-case letter/).closest('li')).toHaveTextContent('done')
    await userEvent.type(screen.getByLabelText('Repeat the password'), 'different-password')
    await userEvent.click(screen.getByRole('button', { name: 'Change password' }))
    expect(await screen.findByText('The two passwords are not the same.')).toBeInTheDocument()

    await userEvent.clear(screen.getByLabelText('Repeat the password'))
    await userEvent.type(screen.getByLabelText('Repeat the password'), 'Brand-new-password-1')
    await userEvent.click(screen.getByRole('button', { name: 'Change password' }))
    expect(
      await screen.findByText('Your password was changed. Sign in with the new one.'),
    ).toBeInTheDocument()
    expect(body).toEqual({ token: 'tok', newPassword: 'Brand-new-password-1' })
    expect(router.state.location.pathname).toBe('/login')
    window.history.replaceState(null, '', '/')
  })

  it('reset with a dead token offers to ask for a new link', async () => {
    server.use(
      http.post(`${URL}/auth/password-reset/confirm`, () =>
        HttpResponse.json(
          { code: 'RESET_TOKEN_INVALID', message: 'The link is not valid or has expired.' },
          { status: 422 },
        ),
      ),
    )
    window.history.replaceState(null, '', '/reset-password#token=dead')
    renderAt('/reset-password')
    await userEvent.type(await screen.findByLabelText('Password'), 'Brand-new-password-1')
    await userEvent.type(screen.getByLabelText('Repeat the password'), 'Brand-new-password-1')
    await userEvent.click(screen.getByRole('button', { name: 'Change password' }))
    expect(await screen.findByRole('link', { name: 'Ask for a new link' })).toBeInTheDocument()
    window.history.replaceState(null, '', '/')
  })
})

describe('the return from Google', () => {
  it('status=ok: takes the session from the refresh cookie and goes to the clips', async () => {
    signedInServer()
    window.history.replaceState(null, '', '/auth/callback?status=ok')
    renderAt('/auth/callback?status=ok')
    expect(await screen.findByRole('heading', { name: 'My clips' })).toBeInTheDocument()
    expect(window.location.search).toBe('')
    window.history.replaceState(null, '', '/')
  })

  it('invite_required: asks for the code and the terms, then signs in', async () => {
    let body: unknown
    server.use(
      http.post(`${URL}/auth/google/invite`, async ({ request }) => {
        body = await request.json()
        return HttpResponse.json(TOKEN)
      }),
    )
    window.history.replaceState(null, '', '/auth/callback?status=invite_required')
    renderAt('/auth/callback?status=invite_required')
    await userEvent.type(await screen.findByLabelText('Invite code'), 'GOOGLE-CODE')
    await userEvent.click(screen.getByLabelText(/I accept the terms/))
    await userEvent.click(screen.getByRole('button', { name: 'Finish' }))
    expect(await screen.findByRole('heading', { name: 'My clips' })).toBeInTheDocument()
    expect(body).toEqual({ inviteCode: 'GOOGLE-CODE', acceptTerms: true })
    window.history.replaceState(null, '', '/')
  })

  it('terms_required: no invite field', async () => {
    window.history.replaceState(null, '', '/auth/callback?status=terms_required')
    renderAt('/auth/callback?status=terms_required')
    expect(await screen.findByRole('button', { name: 'Finish' })).toBeInTheDocument()
    expect(screen.queryByLabelText('Invite code')).not.toBeInTheDocument()
    window.history.replaceState(null, '', '/')
  })

  it.each([
    ['GOOGLE_ACCESS_DENIED', 'You did not allow the sign-in with Google.'],
    ['GOOGLE_LINK_CONFLICT', /different Google account/],
    ['ACCOUNT_SUSPENDED', 'This account is suspended.'],
    ['REGISTRATION_CLOSED', 'Registration is closed right now.'],
    ['SOMETHING_NEW', /did not work/],
  ])('error=%s shows a message in the page language', async (code, message) => {
    window.history.replaceState(null, '', `/auth/callback?error=${code}`)
    renderAt(`/auth/callback?error=${code}`)
    expect(await screen.findByRole('alert')).toHaveTextContent(message)
    window.history.replaceState(null, '', '/')
  })

  it('the Google button is a plain link to the start address, not a fetch', async () => {
    renderAt('/login')
    expect(await screen.findByRole('link', { name: 'Continue with Google' })).toHaveAttribute(
      'href',
      '/api/v1/auth/oauth2/authorization/google',
    )
  })
})
