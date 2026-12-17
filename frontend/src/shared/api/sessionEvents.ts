type Listener = () => void

const listeners = new Set<Listener>()

/** Told when the session could not be renewed, so the screen can go back to the sign-in page. */
export function onSessionLost(listener: Listener): () => void {
  listeners.add(listener)
  return () => listeners.delete(listener)
}

export function emitSessionLost(): void {
  listeners.forEach((listener) => listener())
}
