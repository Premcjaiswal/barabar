import { Navigate, Outlet, useLocation } from 'react-router-dom'
import { Skeleton } from '../../components/primitives'
import { useAuth } from './AuthProvider'

/** Where to go after signing in: the page the visitor was sent away from, or home. */
// eslint-disable-next-line react/only-export-components
export function useReturnTo(): string {
  const location = useLocation()
  const from = (location.state as { from?: string } | null)?.from
  // Only ever return to a path inside this app, never to an absolute URL.
  return typeof from === 'string' && from.startsWith('/') && !from.startsWith('//') ? from : '/'
}

function Restoring() {
  return (
    <div className="flex min-h-dvh items-center justify-center bg-paper" role="status" aria-label="Loading">
      <Skeleton className="h-10 w-40" />
    </div>
  )
}

/** Pages for signed-in people. Anyone else is sent to log in and brought back afterwards. */
export function RequireAuth() {
  const { status } = useAuth()
  const location = useLocation()

  if (status === 'loading') return <Restoring />
  if (status === 'anonymous') {
    const from = location.pathname + location.search + location.hash
    return <Navigate to="/login" replace state={{ from }} />
  }
  return <Outlet />
}

/** Log in and register: pointless once signed in, so go where the visitor was heading. */
export function AnonymousOnly() {
  const { status } = useAuth()
  const returnTo = useReturnTo()

  if (status === 'loading') return <Restoring />
  if (status === 'authenticated') return <Navigate to={returnTo} replace />
  return <Outlet />
}
