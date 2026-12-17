import '@testing-library/jest-dom/vitest'
import { afterAll, afterEach, beforeAll } from 'vitest'
import { cleanup } from '@testing-library/react'
import i18n from '../shared/i18n'
import { setAccessToken } from '../shared/api/tokenStore'
import { applyDocumentLanguage } from '../shared/i18n/languages'
import { server } from './server'

// Node's fetch needs absolute addresses; the app uses relative ones ("/api/v1/..."), as a browser does.
// The wrapper goes on top of the mock server's own fetch, so the mock sees the absolute address.
beforeAll(() => {
  server.listen({ onUnhandledFrame: 'error' })
  const mockedFetch = globalThis.fetch
  globalThis.fetch = ((input: RequestInfo | URL, init?: RequestInit) =>
    mockedFetch(
      typeof input === 'string' && input.startsWith('/') ? `http://localhost${input}` : input,
      init,
    )) as typeof fetch
})
afterAll(() => server.close())

// jsdom has no layout engine: these two browser features are stubbed so the motion library can start.
class FakeIntersectionObserver {
  observe() {}
  unobserve() {}
  disconnect() {}
  takeRecords() {
    return []
  }
}
Object.defineProperty(window, 'IntersectionObserver', { value: FakeIntersectionObserver, configurable: true })
if (!window.matchMedia) {
  Object.defineProperty(window, 'matchMedia', {
    configurable: true,
    value: (query: string) => ({
      matches: false,
      media: query,
      addEventListener() {},
      removeEventListener() {},
      addListener() {},
      removeListener() {},
      onchange: null,
      dispatchEvent: () => false,
    }),
  })
}

afterEach(async () => {
  cleanup()
  server.resetHandlers()
  setAccessToken(null)
  window.localStorage.clear()
  await i18n.changeLanguage('en')
  applyDocumentLanguage('en')
})
