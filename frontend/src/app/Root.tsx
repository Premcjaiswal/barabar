import { Outlet, ScrollRestoration } from 'react-router-dom'
import { ToastProvider } from '../components/Toast'
import { AuthProvider } from '../features/auth/AuthProvider'

/** Providers that need the router (for navigation) sit here, above every page. */
export function Root() {
  return (
    <AuthProvider>
      <ToastProvider>
        <Outlet />
        {/* A new page starts at its top; going back returns to where the reader was. */}
        <ScrollRestoration />
      </ToastProvider>
    </AuthProvider>
  )
}
