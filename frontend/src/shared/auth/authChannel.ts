const NAME = 'split-auth'

/** Tells the other tabs of this browser that the user signed out, so they leave the signed-in pages at once. */
export function announceSignOut(): void {
  if (typeof BroadcastChannel === 'undefined') return
  const channel = new BroadcastChannel(NAME)
  channel.postMessage('signed-out')
  channel.close()
}

export function listenForSignOut(callback: () => void): () => void {
  if (typeof BroadcastChannel === 'undefined') return () => {}
  const channel = new BroadcastChannel(NAME)
  channel.onmessage = (event) => {
    if (event.data === 'signed-out') callback()
  }
  return () => channel.close()
}
