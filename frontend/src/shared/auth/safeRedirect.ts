/**
 * Where to go after signing in. Only a path inside this site is accepted. "//evil.com" and "/\evil.com" look
 * like paths but a browser reads them as another site (open redirect), so they fall back to the default.
 */
export function safeRedirect(target: unknown, fallback = '/clips'): string {
  if (typeof target !== 'string') return fallback
  if (!target.startsWith('/') || target.startsWith('//') || target.includes('\\')) return fallback
  if ([...target].some((char) => char.charCodeAt(0) < 32)) return fallback
  return target
}
