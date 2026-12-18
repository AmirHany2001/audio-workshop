import i18n from '../i18n'
import { ApiError, NETWORK_ERROR } from './ApiError'
import { API_BASE, errorFrom, renewSession, requestHeaders } from './client'
import { emitSessionLost } from './sessionEvents'
import { getAccessToken } from './tokenStore'

type Result = { status: number; text: string; retryAfter: string | null }

type Options = {
  /** 0 to 1, as the browser sends the body. */
  onProgress?: (fraction: number) => void
  signal?: AbortSignal
}

/**
 * Sends one file as multipart form data. It uses XMLHttpRequest because fetch cannot report how much of the
 * body was sent. It does its own renewal: a 401 comes back before the body is read, so renewing once and
 * sending again costs almost nothing.
 */
export async function uploadFile<T>(path: string, file: File, options: Options = {}): Promise<T> {
  let result = await attempt(path, file, options)
  if (result.status === 401) {
    const token = await renewSession()
    if (token === null) {
      emitSessionLost()
      throw errorFrom(result.status, result.text, result.retryAfter)
    }
    result = await attempt(path, file, options)
  }
  if (result.status < 200 || result.status >= 300) {
    throw errorFrom(result.status, result.text, result.retryAfter)
  }
  return JSON.parse(result.text) as T
}

function attempt(path: string, file: File, { onProgress, signal }: Options): Promise<Result> {
  return new Promise((resolve, reject) => {
    const xhr = new XMLHttpRequest()
    xhr.open('POST', `${API_BASE}${path}`)
    const token = getAccessToken()
    const headers = requestHeaders(token ? { Authorization: `Bearer ${token}` } : {})
    for (const [name, value] of Object.entries(headers)) xhr.setRequestHeader(name, value)

    xhr.upload.onprogress = (event) => {
      if (event.lengthComputable) onProgress?.(event.loaded / event.total)
    }
    xhr.onload = () =>
      resolve({
        status: xhr.status,
        text: xhr.responseText,
        retryAfter: xhr.getResponseHeader('Retry-After'),
      })
    xhr.onerror = () =>
      reject(new ApiError({ status: 0, code: NETWORK_ERROR, message: i18n.t('error.network') }))
    xhr.onabort = () => reject(new DOMException('The upload was cancelled', 'AbortError'))

    if (signal?.aborted) return xhr.abort()
    signal?.addEventListener('abort', () => xhr.abort(), { once: true })

    const form = new FormData()
    form.append('file', file)
    xhr.send(form)
  })
}
