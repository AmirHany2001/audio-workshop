import { useQuery } from '@tanstack/react-query'
import { Navigate, Outlet } from 'react-router'
import { accountApi, ME_KEY } from '../features/account/accountApi'
import { SessionLoading } from '../shared/auth/SessionLoading'

/**
 * Pages for the administrator. This only decides what is shown: every /admin call is checked again by the server,
 * which reads the role from the database, so a person who reaches the page by hand still gets nothing.
 */
export function RequireAdmin() {
  const me = useQuery({ queryKey: ME_KEY, queryFn: accountApi.me })
  if (me.isPending) return <SessionLoading />
  if (me.data?.role !== 'ADMIN') return <Navigate to="/clips" replace />
  return <Outlet />
}
