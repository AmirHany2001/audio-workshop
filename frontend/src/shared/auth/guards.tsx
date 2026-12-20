import { Navigate, Outlet, useLocation } from 'react-router'
import { useAuth } from './AuthProvider'
import { safeRedirect } from './safeRedirect'
import { SessionLoading } from './SessionLoading'

/** Pages for signed-in people. Others are sent to sign in, and brought back here afterwards. */
export function RequireAuth() {
  const { status, farewell } = useAuth()
  const location = useLocation()
  if (status === 'loading') return <SessionLoading />
  if (status === 'signedOut') {
    // A sign-out on purpose (password changed, account deleted) explains itself and does not bring the person back here.
    const state = farewell ? { notice: farewell } : { from: `${location.pathname}${location.search}` }
    return <Navigate to="/login" replace state={state} />
  }
  return <Outlet />
}

/** Sign-in pages for people who are not signed in yet. A signed-in person goes straight on. */
export function RedirectIfSignedIn() {
  const { status } = useAuth()
  const location = useLocation()
  if (status === 'loading') return <SessionLoading />
  if (status === 'signedIn') {
    const from = (location.state as { from?: unknown } | null)?.from
    return <Navigate to={safeRedirect(from)} replace />
  }
  return <Outlet />
}
