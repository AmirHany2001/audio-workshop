import i18n from '../i18n'
import { ApiError, NETWORK_ERROR, type FieldError } from './ApiError'
import { emitSessionLost } from './sessionEvents'
import { getAccessToken, setAccessToken } from './tokenStore'

const BASE = '/api/v1'

/** Needed by refresh, logout and the Google invite step: a custom header a cross-site page cannot send. */
const CSRF_HEADER = { 'X-Requested-With': 'audio-workshop' }

type Options = {
  method?: 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE'
  body?: unknown
  /** false for the public endpoints (no token, and a 401 is a real answer, not a reason to renew). */
  auth?: boolean
}

type TokenBody = { accessToken: string }

let renewing: Promise<string | null> | null = null

/**
 * Exchanges the refresh cookie for a new access token. Callers that ask while a renewal is running share it
 * (single flight): a second renewal would present an already-rotated cookie and look like theft to the server.
 */
export function renewSession(): Promise<string | null> {
  renewing ??= requestRenewal().finally(() => {
    renewing = null
  })
  return renewing
}

async function requestRenewal(): Promise<string | null> {
  try {
    const response = await fetch(`${BASE}/auth/refresh`, { method: 'POST', headers: headers({}) })
    if (!response.ok) {
      setAccessToken(null)
      return null
    }
    const body = (await response.json()) as TokenBody
    setAccessToken(body.accessToken)
    return body.accessToken
  } catch {
    // The network is down: this is not proof that the session ended, so the token stays as it is.
    return getAccessToken()
  }
}

function headers(extra: Record<string, string>): Record<string, string> {
  return { 'Accept-Language': i18n.language === 'ar' ? 'ar' : 'en', ...CSRF_HEADER, ...extra }
}

export async function apiFetch<T = void>(path: string, options: Options = {}): Promise<T> {
  const { method = 'GET', body, auth = true } = options
  const response = await send(path, method, body, auth)
  if (response.status === 401 && auth) {
    const token = await renewSession()
    if (token === null) {
      emitSessionLost()
      throw await toError(response)
    }
    return read<T>(await send(path, method, body, auth))
  }
  return read<T>(response)
}

async function send(path: string, method: string, body: unknown, auth: boolean): Promise<Response> {
  const extra: Record<string, string> = {}
  const token = getAccessToken()
  if (auth && token) extra.Authorization = `Bearer ${token}`
  if (body !== undefined) extra['Content-Type'] = 'application/json'
  try {
    return await fetch(`${BASE}${path}`, {
      method,
      headers: headers(extra),
      body: body === undefined ? undefined : JSON.stringify(body),
    })
  } catch {
    throw new ApiError({ status: 0, code: NETWORK_ERROR, message: i18n.t('error.network') })
  }
}

async function read<T>(response: Response): Promise<T> {
  if (!response.ok) throw await toError(response)
  // Some answers (204, or 202 for "we sent an e-mail") have no body.
  const text = await response.text()
  return (text ? JSON.parse(text) : undefined) as T
}

async function toError(response: Response): Promise<ApiError> {
  let envelope: { code?: string; message?: string; requestId?: string; fieldErrors?: FieldError[] } = {}
  try {
    envelope = await response.json()
  } catch {
    // not JSON (a proxy page, an empty body): the generic message below is used
  }
  const retry = Number(response.headers.get('Retry-After'))
  return new ApiError({
    status: response.status,
    code: envelope.code ?? 'UNKNOWN',
    message: envelope.message ?? i18n.t('error.generic'),
    requestId: envelope.requestId,
    fieldErrors: envelope.fieldErrors,
    retryAfter: Number.isFinite(retry) && retry > 0 ? retry : undefined,
  })
}
