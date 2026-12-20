/**
 * Tells the "Check your e-mail" tab that the address was just confirmed in another tab of the same browser,
 * so it can move on by itself. Nothing goes to the server, so it reveals nothing about any address.
 * (A confirmation on another device cannot be seen this way; that page tells the person to sign in instead.)
 */
const NAME = 'split-email-verified'

export function announceVerified(): void {
  if (typeof BroadcastChannel === 'undefined') return
  const channel = new BroadcastChannel(NAME)
  channel.postMessage('verified')
  channel.close()
}

/** Calls onVerified when another tab announces it. Returns the cleanup. */
export function listenForVerified(onVerified: () => void): () => void {
  if (typeof BroadcastChannel === 'undefined') return () => {}
  const channel = new BroadcastChannel(NAME)
  channel.onmessage = () => onVerified()
  return () => channel.close()
}
