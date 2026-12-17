/**
 * The links in our e-mails look like /verify-email#token=... The part after "#" is never sent to a server and
 * never appears in access logs. It is read once, then removed from the address bar (and the history entry).
 */
export function takeHashToken(): string | null {
  const params = new URLSearchParams(window.location.hash.replace(/^#/, ''))
  const token = params.get('token')
  if (window.location.hash) {
    window.history.replaceState(window.history.state, '', window.location.pathname + window.location.search)
  }
  return token && token.length > 0 ? token : null
}
