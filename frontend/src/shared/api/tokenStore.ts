/**
 * The access token lives here, in memory only. It is never written to localStorage or a cookie, so a script
 * injected into the page cannot read it later, and it disappears on reload (the refresh cookie brings it back).
 */
let accessToken: string | null = null

export function getAccessToken(): string | null {
  return accessToken
}

export function setAccessToken(token: string | null): void {
  accessToken = token
}
