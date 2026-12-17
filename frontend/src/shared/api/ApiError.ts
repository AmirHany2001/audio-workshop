export type FieldError = { field: string; code: string; message: string }

/** The server's error envelope: { code, message, requestId, fieldErrors }. The message is already translated. */
export class ApiError extends Error {
  readonly status: number
  readonly code: string
  readonly requestId?: string
  readonly fieldErrors: FieldError[]
  /** Seconds to wait before trying again (from the Retry-After header of a 429). */
  readonly retryAfter?: number

  constructor(init: {
    status: number
    code: string
    message: string
    requestId?: string
    fieldErrors?: FieldError[]
    retryAfter?: number
  }) {
    super(init.message)
    this.name = 'ApiError'
    this.status = init.status
    this.code = init.code
    this.requestId = init.requestId
    this.fieldErrors = init.fieldErrors ?? []
    this.retryAfter = init.retryAfter
  }
}

/** The request never reached the server (offline, server asleep and timed out, DNS). */
export const NETWORK_ERROR = 'NETWORK_ERROR'
