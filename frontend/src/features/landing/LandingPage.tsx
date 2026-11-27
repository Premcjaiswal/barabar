import { Link, Navigate } from 'react-router-dom'
import { Skeleton } from '../../components/primitives'
import { useAuth } from '../auth/AuthProvider'
import { Demo } from './Demo'
import { primaryLink, secondaryLink } from './linkStyles'
import { PublicFooter, PublicHeader } from './PublicChrome'

const STEPS = [
  {
    title: 'Add what was paid',
    text: 'Start a circle for a trip, a flat or a group of friends. Anyone in it can add an expense in a few seconds, even for someone who has not joined yet.',
  },
  {
    title: 'Split it your way',
    text: 'Equally, by exact amounts, by percentage or by shares. Every split adds up exactly, to the last paisa.',
  },
  {
    title: 'Settle with the fewest payments',
    text: 'Barabar works out who should pay whom so that everyone ends up square. Record a payment when it is made and the balances follow.',
  },
]

/**
 * The public front page: what Barabar is, an example to try, and the way in.
 * A signed-in visitor has no use for it and goes straight to their overview.
 */
export function LandingPage() {
  const { status } = useAuth()

  if (status === 'loading') {
    return (
      <div className="flex min-h-dvh items-center justify-center bg-paper" role="status" aria-label="Loading">
        <Skeleton className="h-10 w-40" />
      </div>
    )
  }
  if (status === 'authenticated') return <Navigate to="/overview" replace />

  return (
    <div className="flex min-h-dvh flex-col bg-paper text-ink">
      <a
        href="#main"
        className="sr-only focus:not-sr-only focus:fixed focus:left-4 focus:top-4 focus:z-50 focus:rounded-control focus:bg-surface focus:px-4 focus:py-2 focus:font-semibold"
      >
        Skip to content
      </a>
      <PublicHeader />

      <main id="main" className="flex-1">
        <section className="mx-auto w-full max-w-[1080px] px-4 pb-14 pt-10 sm:px-6 sm:pb-20 sm:pt-16">
          <p className="text-xs font-semibold uppercase tracking-[0.06em] text-ink-soft">
            barabar <span lang="hi">(बराबर)</span>: Hindi for equal, even, settled
          </p>
          <h1 className="mt-4 max-w-[14ch] text-[38px] leading-[42px] sm:text-[56px] sm:leading-[60px]">
            Shared costs, kept even.
          </h1>
          <p className="mt-5 max-w-[56ch] text-lg leading-7 text-ink-soft">
            A shared ledger for trips, flats and friends. Add what each person paid, and Barabar works out who owes
            whom, down to the last paisa.
          </p>
          <div className="mt-8 flex flex-wrap gap-3">
            <Link to="/register" className={primaryLink}>
              Create an account
            </Link>
            <Link to="/login" className={secondaryLink}>
              Log in
            </Link>
          </div>
          <p className="mt-4 text-sm text-ink-soft">Free to use. No adverts, and it never touches your money.</p>
        </section>

        <section aria-labelledby="try-it" className="border-y border-line bg-sunken/40">
          <div className="mx-auto w-full max-w-[1080px] px-4 py-12 sm:px-6 sm:py-16">
            <div className="flex flex-wrap items-baseline justify-between gap-x-6 gap-y-1">
              <h2 id="try-it" className="text-[28px] leading-[34px] sm:text-4xl sm:leading-[42px]">
                See it work
              </h2>
              <p className="text-sm text-ink-soft">An example with made-up people. Nothing here is saved or sent anywhere.</p>
            </div>
            <div className="mt-6">
              <Demo />
            </div>
          </div>
        </section>

        <section aria-labelledby="how-it-works" className="mx-auto w-full max-w-[1080px] px-4 py-14 sm:px-6 sm:py-20">
          <h2 id="how-it-works" className="text-[28px] leading-[34px] sm:text-4xl sm:leading-[42px]">
            How it works
          </h2>
          <ol className="mt-6 divide-y divide-line border-y border-line">
            {STEPS.map((step, index) => (
              <li key={step.title} className="grid gap-x-8 gap-y-1 py-6 sm:grid-cols-[4rem_minmax(0,18rem)_minmax(0,1fr)] sm:items-baseline">
                <span aria-hidden="true" className="tabular font-display text-2xl leading-[30px] text-accent-ink">
                  {String(index + 1).padStart(2, '0')}
                </span>
                <h3 className="font-display text-2xl leading-[30px]">{step.title}</h3>
                <p className="max-w-[60ch] text-ink-soft">{step.text}</p>
              </li>
            ))}
          </ol>

          <div className="mt-12 flex flex-col items-start gap-5 rounded-card border border-line bg-surface px-6 py-8 sm:flex-row sm:items-center sm:justify-between sm:px-8">
            <div>
              <h2 className="text-[28px] leading-[34px]">Start your first circle.</h2>
              <p className="mt-1 text-ink-soft">It takes a minute, and the people you add can join whenever they like.</p>
            </div>
            <Link to="/register" className={primaryLink}>
              Create an account
            </Link>
          </div>
        </section>
      </main>

      <PublicFooter />
    </div>
  )
}
