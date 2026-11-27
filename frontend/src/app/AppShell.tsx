import { LogOut, MailWarning, Plus, X } from 'lucide-react'
import { Fragment, useState } from 'react'
import { Link, NavLink, Outlet, useMatch } from 'react-router-dom'
import { Button } from '../components/Button'
import { Dialog } from '../components/Dialog'
import { Seal, Skeleton } from '../components/primitives'
import { useToast } from '../components/Toast'
import { Wordmark } from '../components/Wordmark'
import { useAuth, useUser } from '../features/auth/AuthProvider'
import { useCircles } from '../features/circles/api'
import { initials, messageOf } from '../features/circles/helpers'
import { AddExpenseAnywhere } from '../features/expenses/AddExpenseAnywhere'
import { api } from '../lib/api'
import { cn } from '../lib/cn'
import { devNavItems, navItems } from './navigation'
import type { NavItem } from './navigation'

function RailLink({ item }: { item: NavItem }) {
  const Icon = item.icon
  return (
    <NavLink
      to={item.to}
      end={item.to === '/overview'}
      className={({ isActive }) =>
        cn(
          'flex min-h-11 items-center gap-3 rounded-control px-3 text-sm font-semibold transition-colors duration-150',
          isActive ? 'bg-accent-wash text-accent-ink' : 'text-ink-soft hover:bg-sunken hover:text-ink',
        )
      }
    >
      <Icon aria-hidden="true" className="size-5" strokeWidth={1.5} />
      {item.label}
    </NavLink>
  )
}

function TabLink({ item }: { item: NavItem }) {
  const Icon = item.icon
  return (
    <NavLink
      to={item.to}
      end={item.to === '/overview'}
      className={({ isActive }) =>
        cn(
          'flex min-h-14 flex-1 flex-col items-center justify-center gap-1 text-xs font-semibold transition-colors duration-150',
          isActive ? 'text-accent-ink' : 'text-ink-soft',
        )
      }
    >
      <Icon aria-hidden="true" className="size-5" strokeWidth={1.5} />
      {item.label}
    </NavLink>
  )
}

/** Shown until the email address is confirmed. It informs; it does not block the app. */
function VerifyEmailBanner() {
  const user = useUser()
  const toast = useToast()
  const [dismissed, setDismissed] = useState(false)
  const [sending, setSending] = useState(false)

  if (user.emailVerified || dismissed) return null

  async function resend() {
    setSending(true)
    try {
      await api.post<void>('/auth/resend-verification')
      toast.show('Email sent. Check your inbox.')
    } catch {
      toast.show("Couldn't send the email. Try again in a little while.")
    } finally {
      setSending(false)
    }
  }

  return (
    <div className="mb-8 flex items-start gap-3 rounded-card border border-line bg-accent-wash px-4 py-3">
      <MailWarning aria-hidden="true" className="mt-1 size-5 shrink-0 text-accent-ink" strokeWidth={1.5} />
      <div className="flex min-w-0 flex-1 flex-col items-start gap-1">
        <p className="font-semibold text-ink">Confirm your email</p>
        <p className="text-sm text-ink">
          We sent a link to <span className="break-all font-semibold">{user.email}</span>. Open it to confirm the
          address is yours.
        </p>
        <Button variant="quiet" onClick={resend} loading={sending} className="-ml-4">
          Resend email
        </Button>
      </div>
      <button
        type="button"
        aria-label="Dismiss"
        onClick={() => setDismissed(true)}
        className="-mr-1.5 -mt-1 inline-flex size-11 shrink-0 items-center justify-center rounded-full text-ink-soft hover:bg-surface/60 hover:text-ink"
      >
        <X aria-hidden="true" className="size-5" strokeWidth={1.5} />
      </button>
    </div>
  )
}

/**
 * "Add expense" from the shell, on any page. The circles are fetched when it opens, since
 * most pages never need them. Render it only while open.
 */
function AddExpenseFromShell({ onClose }: { onClose: () => void }) {
  const circles = useCircles()

  if (circles.data && circles.data.length > 0) {
    return <AddExpenseAnywhere circles={circles.data} onClose={onClose} />
  }
  return (
    <Dialog open onOpenChange={(open) => !open && onClose()} title="Add expense">
      {circles.isPending ? (
        <div className="flex flex-col gap-3" aria-busy="true">
          <Skeleton className="h-10 w-2/3" />
          <Skeleton className="h-10 w-1/2" />
        </div>
      ) : circles.isError ? (
        <div className="flex flex-col items-start gap-3">
          <p role="alert">{messageOf(circles.error)}</p>
          <Button variant="secondary" onClick={() => circles.refetch()} loading={circles.isFetching}>
            Try again
          </Button>
        </div>
      ) : (
        <p>
          An expense belongs to a circle, and you are not in one yet.{' '}
          <Link
            to="/circles"
            onClick={onClose}
            className="rounded-sm font-semibold text-accent-ink underline underline-offset-4"
          >
            Start a circle first
          </Link>
        </p>
      )}
    </Dialog>
  )
}

/**
 * The frame around every signed-in page.
 * Desktop (1024px and up): a fixed left rail with "Add expense" and the user at its foot.
 * Below that: a top bar with a link to the account, and a bottom tab bar with a raised "Add" in its centre.
 */
export function AppShell() {
  const onCirclePage = useMatch('/circles/:circleId') !== null
  const items = [...navItems, ...devNavItems]
  const user = useUser()
  const { signOut } = useAuth()
  const [adding, setAdding] = useState(false)
  const [leaving, setLeaving] = useState(false)
  // The raised "Add" sits in the middle of the tab bar.
  const middle = Math.ceil(items.length / 2)

  async function logOut() {
    setLeaving(true)
    await signOut()
  }

  return (
    <div className="min-h-dvh bg-paper text-ink">
      <a
        href="#main"
        className="sr-only focus:not-sr-only focus:fixed focus:left-4 focus:top-4 focus:z-50 focus:rounded-control focus:bg-surface focus:px-4 focus:py-2 focus:font-semibold"
      >
        Skip to content
      </a>

      <aside className="fixed inset-y-0 left-0 hidden w-[232px] flex-col border-r border-line px-4 py-6 lg:flex">
        <div className="px-2">
          <Wordmark />
        </div>
        <nav aria-label="Main" className="mt-10 flex flex-col gap-1">
          {items.map((item) => (
            <RailLink key={item.to} item={item} />
          ))}
        </nav>
        <div className="mt-6 flex-1">
          <Button fullWidth onClick={() => setAdding(true)} icon={<Plus aria-hidden="true" className="size-4" />}>
            Add expense
          </Button>
        </div>
        <div className="flex flex-col gap-1 border-t border-line pt-4">
          <NavLink
            to="/account"
            title={user.name}
            className={({ isActive }) =>
              cn(
                'flex min-h-11 items-center gap-3 rounded-control px-2 text-sm font-semibold transition-colors duration-150',
                isActive ? 'bg-accent-wash text-accent-ink' : 'text-ink hover:bg-sunken',
              )
            }
          >
            <Seal tone="clay" size="sm">
              {initials(user.name)}
            </Seal>
            <span className="min-w-0">
              <span className="block truncate">{user.name}</span>
              <span className="block text-xs font-normal text-ink-soft">Your account</span>
            </span>
          </NavLink>
          <Button
            variant="quiet"
            onClick={logOut}
            loading={leaving}
            icon={<LogOut aria-hidden="true" className="size-4" strokeWidth={1.5} />}
            className="justify-start px-3"
          >
            Log out
          </Button>
        </div>
      </aside>

      <header className="sticky top-0 z-30 flex h-14 items-center justify-between border-b border-line bg-paper/95 px-4 backdrop-blur-sm sm:px-6 lg:hidden">
        <Wordmark />
        <Link
          to="/account"
          aria-label="Your account"
          className="-mr-1 inline-flex size-11 items-center justify-center rounded-full"
        >
          <Seal tone="clay" size="sm">
            {initials(user.name)}
          </Seal>
        </Link>
      </header>

      <main id="main" className="lg:pl-[232px]">
        <div
          className={cn(
            'mx-auto w-full max-w-[720px] px-4 pb-28 pt-8 sm:px-6 lg:max-w-[880px] lg:px-10 lg:pb-16 lg:pt-12',
            // A circle page adds a 300px balances column beside the 880px content column.
            onCirclePage && 'xl:max-w-[1292px]',
          )}
        >
          <VerifyEmailBanner />
          <Outlet />
        </div>
      </main>

      <nav
        aria-label="Main"
        className="fixed inset-x-0 bottom-0 z-30 flex border-t border-line bg-surface pb-[env(safe-area-inset-bottom)] lg:hidden"
      >
        {items.map((item, index) => (
          <Fragment key={item.to}>
            {index === middle && (
              <div className="flex flex-1 items-start justify-center">
                <button
                  type="button"
                  aria-label="Add expense"
                  onClick={() => setAdding(true)}
                  className="-mt-5 inline-flex size-14 items-center justify-center rounded-full bg-accent text-surface shadow-dialog ring-4 ring-surface transition-colors duration-150 hover:bg-accent-ink"
                >
                  <Plus aria-hidden="true" className="size-6" strokeWidth={2} />
                </button>
              </div>
            )}
            <TabLink item={item} />
          </Fragment>
        ))}
      </nav>

      {adding && <AddExpenseFromShell onClose={() => setAdding(false)} />}
    </div>
  )
}
