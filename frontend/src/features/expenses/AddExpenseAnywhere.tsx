import { useState } from 'react'
import { Link } from 'react-router-dom'
import { Button } from '../../components/Button'
import { Dialog } from '../../components/Dialog'
import { Skeleton } from '../../components/primitives'
import { useCircle } from '../circles/api'
import type { CircleSummary } from '../circles/api'
import { messageOf } from '../circles/helpers'
import { CircleSeal } from '../circles/parts'
import { ExpenseDialog } from './ExpenseDialog'

/**
 * Adds an expense from outside a circle: first choose the circle (skipped when there is
 * only one), then the usual expense form. Render it only while open.
 */
export function AddExpenseAnywhere({ circles, onClose }: { circles: CircleSummary[]; onClose: () => void }) {
  const [circleId, setCircleId] = useState<number | null>(circles.length === 1 ? circles[0].id : null)
  const circle = useCircle(circleId ?? 0)

  if (circleId === null) {
    return (
      <Dialog open onOpenChange={(open) => !open && onClose()} title="Add expense" description="Which circle is it for?">
        <ul className="divide-y divide-line rounded-control border border-line">
          {circles.map((c) => (
            <li key={c.id}>
              <button
                type="button"
                onClick={() => setCircleId(c.id)}
                className="flex min-h-14 w-full items-center gap-3 px-3 py-2 text-left transition-colors duration-150 hover:bg-sunken/60"
              >
                <CircleSeal icon={c.icon} id={c.id} size="sm" />
                <span className="min-w-0 flex-1 truncate">{c.name}</span>
                <span className="shrink-0 text-sm text-ink-soft">{c.memberCount === 1 ? 'Just you' : `${c.memberCount} people`}</span>
              </button>
            </li>
          ))}
        </ul>
      </Dialog>
    )
  }

  if (circle.data && circle.data.members.filter((m) => m.status === 'ACTIVE').length > 1) {
    return <ExpenseDialog circle={circle.data} onClose={onClose} />
  }

  // Still loading, failed, or a circle with nobody to split with yet.
  return (
    <Dialog open onOpenChange={(open) => !open && onClose()} title="Add expense">
      {circle.isPending ? (
        <div className="flex flex-col gap-3" aria-busy="true">
          <Skeleton className="h-10 w-2/3" />
          <Skeleton className="h-10 w-1/2" />
        </div>
      ) : circle.isError ? (
        <div className="flex flex-col items-start gap-3">
          <p role="alert">{messageOf(circle.error)}</p>
          <Button variant="secondary" onClick={() => circle.refetch()} loading={circle.isFetching}>
            Try again
          </Button>
        </div>
      ) : (
        <p>
          It's just you in {circle.data.name} so far, so there is no one to split with.{' '}
          <Link
            to={`/circles/${circle.data.id}`}
            className="rounded-sm font-semibold text-accent-ink underline underline-offset-4"
          >
            Add a person first
          </Link>
        </p>
      )}
    </Dialog>
  )
}
