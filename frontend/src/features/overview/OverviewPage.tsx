import { Plus } from 'lucide-react'
import { useState } from 'react'
import { Link } from 'react-router-dom'
import { Button } from '../../components/Button'
import { Card, EmptyState, ErrorState, Skeleton } from '../../components/primitives'
import { cn } from '../../lib/cn'
import { formatMoney } from '../../lib/money'
import { useUser } from '../auth/AuthProvider'
import { CircleRow, InviteLinkDialog, NewCircleDialog } from '../circles/CirclesPage'
import { messageOf } from '../circles/helpers'
import { AddExpenseAnywhere } from '../expenses/AddExpenseAnywhere'
import { ExpenseRowBody, YourEffect } from '../expenses/rows'
import { useOverview } from './api'
import type { Overview } from './api'

const MONTH_NAMES = ['January', 'February', 'March', 'April', 'May', 'June', 'July', 'August', 'September', 'October', 'November', 'December']

function monthName(month: string): string {
  return MONTH_NAMES[Number(month.slice(5, 7)) - 1] ?? month
}

const textLink = 'rounded-sm text-sm font-semibold text-accent-ink underline underline-offset-4'
const sectionTitle = 'text-2xl leading-[30px]'

/** The two typeset lines that sum up every circle: what you are owed and what you owe. */
function Statement({ overview }: { overview: Overview }) {
  const square = overview.owedToYouMinor === 0 && overview.youOweMinor === 0
  return (
    <Card className="px-5 py-5 sm:px-6">
      <h2 className="sr-only">Your position</h2>
      {square ? (
        <p className="font-display text-[32px] leading-[38px] text-ink">All square. Nothing owed either way.</p>
      ) : (
        <dl className="divide-y divide-line">
          <div className="flex flex-wrap items-baseline justify-between gap-x-6 pb-4">
            <dt className="font-display text-2xl leading-[30px] text-ink">You're owed</dt>
            <dd className={cn('tabular font-display text-[40px] leading-[46px]', overview.owedToYouMinor > 0 ? 'text-owed' : 'text-ink-soft')}>
              {formatMoney(overview.owedToYouMinor)}
            </dd>
          </div>
          <div className="flex flex-wrap items-baseline justify-between gap-x-6 pt-4">
            <dt className="font-display text-2xl leading-[30px] text-ink">You owe</dt>
            <dd className={cn('tabular font-display text-[40px] leading-[46px]', overview.youOweMinor > 0 ? 'text-owe' : 'text-ink-soft')}>
              {formatMoney(overview.youOweMinor)}
            </dd>
          </div>
        </dl>
      )}
      <p className="mt-4 border-t border-line pt-4 text-ink-soft">
        Your share in {monthName(overview.month)}:{' '}
        <span className="tabular font-semibold text-ink">{formatMoney(overview.yourShareThisMonthMinor)}</span>
      </p>
    </Card>
  )
}

/** Where a signed-in user lands: their position across all circles, the circles, and the latest expenses. */
export function OverviewPage() {
  const user = useUser()
  const overview = useOverview()
  const [creating, setCreating] = useState(false)
  const [joining, setJoining] = useState(false)
  const [adding, setAdding] = useState(false)
  const firstName = user.name.split(/\s+/)[0]
  const [today] = useState(() =>
    new Date().toLocaleDateString('en-IN', { weekday: 'long', day: 'numeric', month: 'long', year: 'numeric' }),
  )

  const header = (
    <header className="flex flex-col gap-1">
      <h1 className="text-[28px] leading-[34px] lg:text-4xl lg:leading-[42px]">Hello, {firstName}.</h1>
      <p className="text-ink-soft">{today}</p>
    </header>
  )

  if (overview.isPending) {
    return (
      <div className="flex flex-col gap-8" aria-busy="true">
        {header}
        <Card className="flex flex-col gap-4 px-5 py-5 sm:px-6">
          <Skeleton className="h-11 w-3/4" />
          <Skeleton className="h-11 w-2/3" />
          <Skeleton className="h-5 w-1/2" />
        </Card>
        <Card className="flex flex-col gap-4 px-5 py-5 sm:px-6">
          <Skeleton className="h-10 w-2/3" />
          <Skeleton className="h-10 w-1/2" />
          <Skeleton className="h-10 w-3/5" />
        </Card>
      </div>
    )
  }
  if (overview.isError) {
    return (
      <div className="flex flex-col gap-8">
        {header}
        <ErrorState title="We couldn't load your overview." onRetry={() => overview.refetch()} retrying={overview.isFetching}>
          {messageOf(overview.error)}
        </ErrorState>
      </div>
    )
  }

  const data = overview.data
  const dialogs = (
    <>
      <NewCircleDialog open={creating} onOpenChange={setCreating} />
      <InviteLinkDialog open={joining} onOpenChange={setJoining} />
    </>
  )

  if (data.circles.length === 0) {
    return (
      <div className="flex flex-col gap-8">
        {header}
        <EmptyState title="Welcome to Barabar" action={<Button onClick={() => setCreating(true)}>Start your first circle</Button>}>
          A circle is a group you share costs with: a trip, a flat, a regular dinner. Add what each person paid, and
          Barabar keeps track of who owes whom.
        </EmptyState>
        <p className="text-sm text-ink-soft">
          Have an invite link?{' '}
          <button type="button" onClick={() => setJoining(true)} className={textLink}>
            Join a circle
          </button>
        </p>
        {dialogs}
      </div>
    )
  }

  return (
    <div className="flex flex-col gap-8">
      {header}
      <Statement overview={data} />

      <section className="flex flex-col gap-4" aria-labelledby="circles-heading">
        <div className="flex flex-wrap items-baseline justify-between gap-3">
          <h2 id="circles-heading" className={sectionTitle}>
            Your circles
          </h2>
          <Link to="/circles" className={textLink}>
            All circles
          </Link>
        </div>
        <Card className="divide-y divide-line overflow-hidden">
          {data.circles.map((circle) => (
            <CircleRow key={circle.id} circle={circle} />
          ))}
        </Card>
      </section>

      <section className="flex flex-col gap-4" aria-labelledby="recent-heading">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <h2 id="recent-heading" className={sectionTitle}>
            Recent expenses
          </h2>
          <Button onClick={() => setAdding(true)} icon={<Plus aria-hidden="true" className="size-4" />}>
            Add expense
          </Button>
        </div>
        {data.recentExpenses.length === 0 ? (
          <EmptyState title="No expenses yet">Add the first one and Barabar works out everyone's share.</EmptyState>
        ) : (
          <>
            <Card className="overflow-hidden">
              <ul className="divide-y divide-line">
                {data.recentExpenses.map((expense) => (
                  <li key={expense.id}>
                    <Link
                      to={`/circles/${expense.circleId}`}
                      className="flex items-center gap-3 px-5 py-3 transition-colors duration-150 hover:bg-sunken/60 sm:px-6"
                    >
                      <ExpenseRowBody expense={expense} showCircle />
                      <span className="shrink-0 text-right">
                        <YourEffect expense={expense} />
                      </span>
                    </Link>
                  </li>
                ))}
              </ul>
            </Card>
            <Link to="/expenses" className={cn(textLink, 'self-start')}>
              See all expenses
            </Link>
          </>
        )}
      </section>

      {adding && <AddExpenseAnywhere circles={data.circles} onClose={() => setAdding(false)} />}
      {dialogs}
    </div>
  )
}
