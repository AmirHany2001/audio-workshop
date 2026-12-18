import i18n from '../i18n'
import { ApiError, NETWORK_ERROR, type FieldError } from './ApiError'
import { emitSessionLost } from './sessionEvents'
import { getAccessToken, setAccessToken } from './tokenStore'

export const API_BASE = '/api/v1'

/** Needed by refresh, logout and the Google invite step: a custom header a cross-site page cannot send. */
const CSRF_HEADER = { 'X-Requested-With': 'audio-workshop' }

type Options = {
  method?: 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE'
  body?: unknown
  /** false for the public endpoints (no token, and a 401 is a real answer, not a reason to renew). */
  auth?: boolean
  /** 'blob' for a file (a download); the default reads JSON. */
  parse?: 'json' | 'blob'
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
    const response = await fetch(`${API_BASE}/auth/refresh`, { method: 'POST', headers: requestHeaders({}) })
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

export function requestHeaders(extra: Record<string, string>): Record<string, string> {
  return { 'Accept-Language': i18n.language === 'ar' ? 'ar' : 'en', ...CSRF_HEADER, ...extra }
}

export async function apiFetch<T = void>(path: string, options: Options = {}): Promise<T> {
  const { method = 'GET', body, auth = true, parse = 'json' } = options
  const response = await send(path, method, body, auth)
  if (response.status === 401 && auth) {
    const token = await renewSession()
    if (token === null) {
      emitSessionLost()
      throw await toError(response)
    }
    return read<T>(await send(path, method, body, auth), parse)
  }
  return read<T>(response, parse)
}

async function send(path: string, method: string, body: unknown, auth: boolean): Promise<Response> {
  const extra: Record<string, string> = {}
  const token = getAccessToken()
  if (auth && token) extra.Authorization = `Bearer ${token}`
  if (body !== undefined) extra['Content-Type'] = 'application/json'
  try {
    return await fetch(`${API_BASE}${path}`, {
      method,
      headers: requestHeaders(extra),
      body: body === undefined ? undefined : JSON.stringify(body),
    })
  } catch {
    throw new ApiError({ status: 0, code: NETWORK_ERROR, message: i18n.t('error.network') })
  }
}

async function read<T>(response: Response, parse: 'json' | 'blob'): Promise<T> {
  if (!response.ok) throw await toError(response)
  if (parse === 'blob') return (await response.blob()) as T
  // Some answers (204, or 202 for "we sent an e-mail") have no body.
  const text = await response.text()
  return (text ? JSON.parse(text) : undefined) as T
}

async function toError(response: Response): Promise<ApiError> {
  return errorFrom(
    response.status,
    await response.text().catch(() => ''),
    response.headers.get('Retry-After'),
  )
}

/** Builds the error from a status, the raw body and the Retry-After header (the upload code has no Response). */
export function errorFrom(status: number, text: string, retryAfter: string | null): ApiError {
  let envelope: { code?: string; message?: string; requestId?: string; fieldErrors?: FieldError[] } = {}
  try {
    envelope = JSON.parse(text)
  } catch {
    // not JSON (a proxy page, an empty body): the generic message below is used
  }
  const retry = Number(retryAfter)
  return new ApiError({
    status,
    code: envelope.code ?? 'UNKNOWN',
    message: envelope.message ?? i18n.t('error.generic'),
    requestId: envelope.requestId,
    fieldErrors: envelope.fieldErrors,
    retryAfter: Number.isFinite(retry) && retry > 0 ? retry : undefined,
  })
}
