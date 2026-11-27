import { Link } from 'react-router-dom'
import { Wordmark } from '../../components/Wordmark'
import { primaryLink, quietLink, secondaryLink } from './linkStyles'
import { useAuth } from '../auth/AuthProvider'

/** The bar across the top of the public pages: the wordmark, and the way in. */
export function PublicHeader() {
  const { status } = useAuth()
  return (
    <header className="mx-auto flex w-full max-w-[1080px] items-center justify-between gap-4 px-4 py-5 sm:px-6">
      <Wordmark />
      <nav aria-label="Account" className="flex items-center gap-1 sm:gap-2">
        {status === 'authenticated' ? (
          <Link to="/overview" className={secondaryLink}>
            Open Barabar
          </Link>
        ) : (
          <>
            <Link to="/login" className={quietLink}>
              Log in
            </Link>
            {/* On a phone the page's own button, just below, is enough. */}
            <span className="hidden sm:inline">
              <Link to="/register" className={primaryLink}>
                Create an account
              </Link>
            </span>
          </>
        )}
      </nav>
    </header>
  )
}

export function PublicFooter() {
  const link = 'rounded-sm underline underline-offset-4 hover:text-ink'
  return (
    <footer className="border-t border-line">
      <div className="mx-auto flex w-full max-w-[1080px] flex-col gap-3 px-4 py-8 text-sm text-ink-soft sm:flex-row sm:items-center sm:justify-between sm:px-6">
        <p>Barabar is a student project. It keeps a record of who paid; it never moves money.</p>
        <nav aria-label="Legal" className="flex gap-5">
          <Link to="/privacy" className={link}>
            Privacy
          </Link>
          <Link to="/terms" className={link}>
            Terms
          </Link>
        </nav>
      </div>
    </footer>
  )
}
