import { Link, useParams } from 'react-router-dom'
import { NotFoundContent } from '../../app/SystemPages'
import { ErrorState, Skeleton } from '../../components/primitives'
import { ApiError } from '../../lib/api'
import { useCircle } from '../circles/api'
import { messageOf } from '../circles/helpers'
import { ExpenseSection } from './ExpenseSection'

const backLink = 'self-start rounded-sm text-sm font-semibold text-accent-ink underline underline-offset-4'
const title = 'break-words text-[28px] leading-[34px] lg:text-4xl lg:leading-[42px]'

/** Every expense in every circle the viewer is in, with search, category and date range. */
export function AllExpensesPage() {
  return (
    <div className="flex flex-col gap-6">
      <header className="flex flex-col gap-4">
        <Link to="/overview" className={backLink}>
          Overview
        </Link>
        <h1 className={title}>All expenses</h1>
      </header>
      <ExpenseSection variant="page" />
    </div>
  )
}

/** One circle's full expense list. */
export function CircleExpensesPage() {
  const id = Number(useParams().circleId)
  const circle = useCircle(id)

  if (!Number.isInteger(id) || id <= 0) return <NotFoundContent />
  if (circle.isPending) {
    return (
      <div className="flex flex-col gap-6" aria-busy="true">
        <Skeleton className="h-10 w-1/2" />
        <Skeleton className="h-24 w-full" />
      </div>
    )
  }
  if (circle.isError) {
    if (circle.error instanceof ApiError && circle.error.status === 404) return <NotFoundContent />
    return (
      <ErrorState title="We couldn't load this circle." onRetry={() => circle.refetch()} retrying={circle.isFetching}>
        {messageOf(circle.error)}
      </ErrorState>
    )
  }

  return (
    <div className="flex flex-col gap-6">
      <header className="flex flex-col gap-4">
        <Link to={`/circles/${id}`} className={backLink}>
          {circle.data.name}
        </Link>
        <h1 className={title}>Expenses in {circle.data.name}</h1>
      </header>
      <ExpenseSection circle={circle.data} variant="page" />
    </div>
  )
}
