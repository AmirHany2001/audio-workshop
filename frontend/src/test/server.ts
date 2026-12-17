import { http, HttpResponse } from 'msw'
import { setupServer } from 'msw/node'

/** Every test starts from "nobody is signed in": the session refresh answers 401. */
export const defaultHandlers = [
  http.post('http://localhost/api/v1/auth/refresh', () =>
    HttpResponse.json({ code: 'REFRESH_INVALID', message: 'no session', requestId: 'r' }, { status: 401 }),
  ),
  http.get('http://localhost/api/v1/auth/registration-mode', () =>
    HttpResponse.json({ mode: 'INVITE_ONLY' }),
  ),
]

export const server = setupServer(...defaultHandlers)
