import { http, HttpResponse } from 'msw'
import { describe, expect, it, vi } from 'vitest'
import i18n from '../i18n'
import { server } from '../../test/server'
import { ApiError, NETWORK_ERROR } from './ApiError'
import { apiFetch } from './client'
import { onSessionLost } from './sessionEvents'
import { getAccessToken, setAccessToken } from './tokenStore'

const URL = 'http://localhost/api/v1'

describe('apiFetch', () => {
  it('sends the token, the language and the marker header', async () => {
    setAccessToken('t-1')
    let seen: Headers | undefined
    server.use(
      http.get(`${URL}/me`, ({ request }) => {
        seen = request.headers
        return HttpResponse.json({ id: 1 })
      }),
    )
    await apiFetch('/me')
    expect(seen?.get('authorization')).toBe('Bearer t-1')
    expect(seen?.get('accept-language')).toBe('en')
    expect(seen?.get('x-requested-with')).toBe('audio-workshop')

    await i18n.changeLanguage('ar')
    await apiFetch('/me')
    expect(seen?.get('accept-language')).toBe('ar')
  })

  it('renews once on a 401 and repeats the request with the new token', async () => {
    setAccessToken('old')
    let refreshCalls = 0
    server.use(
      http.post(`${URL}/auth/refresh`, () => {
        refreshCalls++
        return HttpResponse.json({ accessToken: 'new', tokenType: 'Bearer', expiresIn: 900 })
      }),
      http.get(`${URL}/me`, ({ request }) =>
        request.headers.get('authorization') === 'Bearer new'
          ? HttpResponse.json({ id: 1 })
          : HttpResponse.json({ code: 'UNAUTHORIZED', message: 'x' }, { status: 401 }),
      ),
    )
    await expect(apiFetch('/me')).resolves.toEqual({ id: 1 })
    expect(refreshCalls).toBe(1)
    expect(getAccessToken()).toBe('new')
  })

  it('two requests that fail together share one renewal (single flight)', async () => {
    setAccessToken('old')
    let refreshCalls = 0
    server.use(
      http.post(`${URL}/auth/refresh`, async () => {
        refreshCalls++
        await new Promise((resolve) => setTimeout(resolve, 30))
        return HttpResponse.json({ accessToken: 'new', tokenType: 'Bearer', expiresIn: 900 })
      }),
      http.get(`${URL}/a`, ({ request }) =>
        request.headers.get('authorization') === 'Bearer new'
          ? HttpResponse.json({ ok: 'a' })
          : HttpResponse.json({ code: 'UNAUTHORIZED', message: 'x' }, { status: 401 }),
      ),
      http.get(`${URL}/b`, ({ request }) =>
        request.headers.get('authorization') === 'Bearer new'
          ? HttpResponse.json({ ok: 'b' })
          : HttpResponse.json({ code: 'UNAUTHORIZED', message: 'x' }, { status: 401 }),
      ),
    )
    const [a, b] = await Promise.all([apiFetch('/a'), apiFetch('/b')])
    expect(a).toEqual({ ok: 'a' })
    expect(b).toEqual({ ok: 'b' })
    expect(refreshCalls).toBe(1)
  })

  it('does not loop: a request that is still 401 after the renewal fails', async () => {
    setAccessToken('old')
    let calls = 0
    server.use(
      http.post(`${URL}/auth/refresh`, () =>
        HttpResponse.json({ accessToken: 'new', tokenType: 'Bearer', expiresIn: 900 }),
      ),
      http.get(`${URL}/me`, () => {
        calls++
        return HttpResponse.json({ code: 'UNAUTHORIZED', message: 'no' }, { status: 401 })
      }),
    )
    await expect(apiFetch('/me')).rejects.toMatchObject({ status: 401 })
    expect(calls).toBe(2) // the first try and one repeat, never more
  })

  it('tells the app the session is lost when the renewal fails', async () => {
    setAccessToken('old')
    const lost = vi.fn()
    const stop = onSessionLost(lost)
    server.use(
      http.get(`${URL}/me`, () => HttpResponse.json({ code: 'UNAUTHORIZED', message: 'x' }, { status: 401 })),
    )
    await expect(apiFetch('/me')).rejects.toBeInstanceOf(ApiError)
    stop()
    expect(lost).toHaveBeenCalledTimes(1)
    expect(getAccessToken()).toBeNull()
  })

  it('a public call that gets 401 is an answer, not a reason to renew', async () => {
    let refreshCalls = 0
    server.use(
      http.post(`${URL}/auth/refresh`, () => {
        refreshCalls++
        return HttpResponse.json({}, { status: 401 })
      }),
      http.post(`${URL}/auth/login`, () =>
        HttpResponse.json(
          { code: 'INVALID_CREDENTIALS', message: 'Wrong e-mail or password.' },
          { status: 401 },
        ),
      ),
    )
    await expect(apiFetch('/auth/login', { method: 'POST', body: {}, auth: false })).rejects.toMatchObject({
      code: 'INVALID_CREDENTIALS',
    })
    expect(refreshCalls).toBe(0)
  })

  it('turns the error envelope into an ApiError with fields and Retry-After', async () => {
    server.use(
      http.post(`${URL}/auth/register`, () =>
        HttpResponse.json(
          {
            code: 'VALIDATION_FAILED',
            message: 'Invalid.',
            requestId: 'req-1',
            fieldErrors: [{ field: 'email', code: 'validation.email', message: 'Bad e-mail.' }],
          },
          { status: 422, headers: { 'Retry-After': '30' } },
        ),
      ),
    )
    const error = await apiFetch('/auth/register', { method: 'POST', body: {}, auth: false }).catch((e) => e)
    expect(error).toBeInstanceOf(ApiError)
    expect(error).toMatchObject({
      status: 422,
      code: 'VALIDATION_FAILED',
      requestId: 'req-1',
      retryAfter: 30,
    })
    expect(error.fieldErrors).toEqual([{ field: 'email', code: 'validation.email', message: 'Bad e-mail.' }])
  })

  it('reports an unreachable server as a network error', async () => {
    server.use(http.get(`${URL}/me`, () => HttpResponse.error()))
    await expect(apiFetch('/me', { auth: false })).rejects.toMatchObject({ code: NETWORK_ERROR })
  })

  it('never writes the token to localStorage or sessionStorage', async () => {
    server.use(
      http.post(`${URL}/auth/refresh`, () =>
        HttpResponse.json({ accessToken: 'secret-token-value', tokenType: 'Bearer', expiresIn: 900 }),
      ),
      http.get(`${URL}/me`, ({ request }) =>
        request.headers.get('authorization') ? HttpResponse.json({}) : HttpResponse.json({}, { status: 401 }),
      ),
    )
    await apiFetch('/me')
    expect(JSON.stringify({ ...window.localStorage })).not.toContain('secret-token-value')
    expect(JSON.stringify({ ...window.sessionStorage })).not.toContain('secret-token-value')
  })
})
