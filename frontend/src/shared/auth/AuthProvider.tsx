import { useQueryClient } from '@tanstack/react-query'
import { createContext, useCallback, useContext, useEffect, useMemo, useState, type ReactNode } from 'react'
import { apiFetch, renewSession } from '../api/client'
import { onSessionLost } from '../api/sessionEvents'
import { setAccessToken } from '../api/tokenStore'
import { announceSignOut, listenForSignOut } from './authChannel'

export type AuthStatus = 'loading' | 'signedOut' | 'signedIn'

/** Why the person was signed out on purpose: the sign-in page shows a matching message. */
export type SignOutNotice = 'passwordChanged' | 'accountDeleted' | 'signedOutEverywhere'

type AuthContextValue = {
  status: AuthStatus
  /** Called with the access token a successful sign-in returned. */
  signIn: (accessToken: string) => void
  signOut: (notice?: SignOutNotice) => Promise<void>
  /** The reason of the sign-out that just happened, until the next sign-in. */
  farewell: SignOutNotice | null
}

const AuthContext = createContext<AuthContextValue | null>(null)

export function AuthProvider({ children }: { children: ReactNode }) {
  const [status, setStatus] = useState<AuthStatus>('loading')
  const [farewell, setFarewell] = useState<SignOutNotice | null>(null)
  const queryClient = useQueryClient()

  const leave = useCallback(() => {
    setAccessToken(null)
    queryClient.clear() // nothing of the last person stays in memory
    setStatus('signedOut')
  }, [queryClient])

  // At page load the token is gone (it lives in memory), so the refresh cookie brings the session back.
  useEffect(() => {
    let cancelled = false
    void renewSession().then((token) => {
      if (!cancelled) setStatus(token ? 'signedIn' : 'signedOut')
    })
    return () => {
      cancelled = true
    }
  }, [])

  useEffect(() => onSessionLost(leave), [leave])
  useEffect(() => listenForSignOut(leave), [leave])

  const signIn = useCallback((accessToken: string) => {
    setAccessToken(accessToken)
    setFarewell(null)
    setStatus('signedIn')
  }, [])

  const signOut = useCallback(
    async (notice?: SignOutNotice) => {
      try {
        await apiFetch('/auth/logout', { method: 'POST', auth: false })
      } catch {
        // The local sign-out must happen even if the server could not be reached.
      }
      setFarewell(notice ?? null)
      leave()
      announceSignOut()
    },
    [leave],
  )

  const value = useMemo(() => ({ status, signIn, signOut, farewell }), [status, signIn, signOut, farewell])
  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>
}

export function useAuth(): AuthContextValue {
  const value = useContext(AuthContext)
  if (!value) throw new Error('useAuth must be used inside AuthProvider')
  return value
}
