import { CircleDot, HandCoins, Receipt, Repeat, UserRound } from 'lucide-react'
import type { LucideIcon } from 'lucide-react'
import { createElement, useState } from 'react'
import { useSearchParams } from 'react-router-dom'
import { Button } from '../../components/Button'
import { ChoiceChips } from '../../components/ChoiceChips'
import { Card, EmptyState, ErrorState, Seal, Skeleton } from '../../components/primitives'
import { useToast } from '../../components/Toast'
import { formatDay, formatWhen, todayIso } from '../../lib/dates'
import { settlementsApi } from '../balances/api'
import { useCircles } from '../circles/api'
import { messageOf } from '../circles/helpers'
import { expensesApi, useRefreshLedger } from '../expenses/api'
import { useActivity } from './api'
import type { Activity } from './api'
import { describeActivity } from './wording'

const ICONS: Record<string, LucideIcon> = { EXPENSE: Receipt, SETTLEMENT: HandCoins, MEMBER: UserRound, CIRCLE: CircleDot, RECURRING: Repeat }

/** 0 stands for "all circles" in the filter, since a circle's id is never 0. */
const ALL = 0

function Entry({ activity, withCircle }: { activity: Activity; withCircle: boolean }) {
  const refresh = useRefreshLedger(activity.circleId)
  const toast = useToast()
  const [restoring, setRestoring] = useState(false)
  const sentence = describeActivity(activity, withCircle)

  async function restore() {
    if (activity.entityId === null) return
    setRestoring(true)
    try {
      if (activity.entityType === 'SETTLEMENT') {
        await settlementsApi.restore(activity.circleId, activity.entityId)
        toast.show('Payment restored')
      } else {
        await expensesApi.restore(activity.circleId, activity.entityId)
        toast.show('Expense restored')
      }
    } catch (error) {
      toast.show(messageOf(error))
    } finally {
      // Either way the timeline may have changed: it worked, or someone else got there first.
      await refresh()
      setRestoring(false)
    }
  }

  return (
    <li className="flex items-center gap-3 px-5 py-3 sm:px-6">
      <Seal tone="sand" size="sm">
        {createElement(ICONS[activity.entityType ?? ''] ?? CircleDot, { className: 'size-4', strokeWidth: 1.5 })}
      </Seal>
      <div className="min-w-0 flex-1">
        <p className="break-words text-ink">{sentence}</p>
        <p className="text-sm text-ink-soft">
          <time dateTime={activity.createdAt}>{formatWhen(activity.createdAt)}</time>
        </p>
      </div>
      {activity.canRestore && (
        <Button variant="secondary" onClick={() => void restore()} loading={restoring} aria-label={`Restore: ${sentence}`}>
          Restore
        </Button>
      )}
    </li>
  )
}

/** Everything that has happened in the viewer's circles, newest first, one circle or all. */
export function ActivityPage() {
  const circles = useCircles()
  const [params, setParams] = useSearchParams()
  const requested = Number(params.get('circle'))
  const circleId = Number.isInteger(requested) && requested > 0 ? requested : ALL
  const activity = useActivity(circleId === ALL ? null : circleId)

  const entries = activity.data?.pages.flatMap((page) => page.items) ?? []
  // Group consecutive entries that happened on the same day where the viewer is.
  const days: Array<{ date: string; items: Activity[] }> = []
  for (const entry of entries) {
    const date = todayIso(new Date(entry.createdAt))
    const last = days[days.length - 1]
    if (last && last.date === date) last.items.push(entry)
    else days.push({ date, items: [entry] })
  }

  const circleOptions = [
    { value: ALL, label: 'All circles' },
    ...(circles.data ?? []).map((c) => ({ value: c.id, label: c.name })),
  ]

  return (
    <div className="flex flex-col gap-6">
      <h1 className="text-[28px] leading-[34px] lg:text-4xl lg:leading-[42px]">Activity</h1>

      {/* With one circle or none there is nothing to choose between. */}
      {(circles.data?.length ?? 0) > 1 && (
        <ChoiceChips
          label="Show"
          value={circleId}
          onChange={(next) => setParams(next === ALL ? {} : { circle: String(next) }, { replace: true })}
          options={circleOptions}
        />
      )}

      {activity.isPending ? (
        <Card className="flex flex-col gap-4 px-5 py-5 sm:px-6" aria-busy="true">
          <Skeleton className="h-10 w-3/4" />
          <Skeleton className="h-10 w-2/3" />
          <Skeleton className="h-10 w-1/2" />
        </Card>
      ) : activity.isError ? (
        <ErrorState title="We couldn't load the activity." onRetry={() => activity.refetch()} retrying={activity.isFetching}>
          {messageOf(activity.error)}
        </ErrorState>
      ) : entries.length === 0 ? (
        <EmptyState title="Nothing has happened yet">
          When someone adds an expense, records a payment or joins a circle, it is noted here.
        </EmptyState>
      ) : (
        <div className="flex flex-col gap-5">
          {days.map((day) => (
            <section key={day.date} className="flex flex-col gap-2">
              <h2 className="font-sans text-xs font-semibold uppercase tracking-[0.06em] text-ink-soft">{formatDay(day.date)}</h2>
              <Card className="overflow-hidden">
                <ul className="divide-y divide-line">
                  {day.items.map((entry) => (
                    <Entry key={entry.id} activity={entry} withCircle={circleId === ALL} />
                  ))}
                </ul>
              </Card>
            </section>
          ))}
          {activity.hasNextPage && (
            <Button variant="secondary" onClick={() => void activity.fetchNextPage()} loading={activity.isFetchingNextPage}>
              Load earlier activity
            </Button>
          )}
        </div>
      )}
    </div>
  )
}
