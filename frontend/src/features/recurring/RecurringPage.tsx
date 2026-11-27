import { Plus } from 'lucide-react'
import { useState } from 'react'
import { Link, useParams } from 'react-router-dom'
import { NotFoundContent } from '../../app/SystemPages'
import { Button } from '../../components/Button'
import { Card, EmptyState, ErrorState, Skeleton } from '../../components/primitives'
import { useToast } from '../../components/Toast'
import { ApiError } from '../../lib/api'
import { cn } from '../../lib/cn'
import { formatDate } from '../../lib/dates'
import { formatMoney } from '../../lib/money'
import { useCircle } from '../circles/api'
import type { CircleDetail } from '../circles/api'
import { messageOf } from '../circles/helpers'
import { ConfirmDialog } from '../circles/parts'
import { useRefreshLedger } from '../expenses/api'
import { ExpenseDialog } from '../expenses/ExpenseDialog'
import { FREQUENCY_LABELS, recurringApi, useRecurring } from './api'
import type { Recurring } from './api'

/** The four states a person needs to tell apart. "Needs attention" is a paused template the system stopped. */
function statusOf(template: Recurring): { label: string; tone: string } {
  if (template.needsAttention) return { label: 'Needs attention', tone: 'bg-owe-wash text-owe' }
  if (template.status === 'ACTIVE') return { label: 'Active', tone: 'bg-owed-wash text-owed' }
  if (template.status === 'PAUSED') return { label: 'Paused', tone: 'bg-sunken text-ink-soft' }
  return { label: 'Ended', tone: 'bg-sunken text-ink-soft' }
}

function whenText(template: Recurring): string {
  if (template.needsAttention) {
    return 'Someone in it has left the circle. Edit who it is split between, then resume it.'
  }
  if (template.status === 'ACTIVE') {
    const until = template.endDate ? `, until ${formatDate(template.endDate)}` : ''
    return `Next on ${formatDate(template.nextRunDate)}${until}`
  }
  if (template.status === 'PAUSED') return 'Paused. Nothing is added until you resume it.'
  return template.endDate ? `Ended on ${formatDate(template.endDate)}` : 'Ended'
}

type Open = { kind: 'add' } | { kind: 'edit'; template: Recurring } | { kind: 'delete'; template: Recurring }

function RecurringList({ circle }: { circle: CircleDetail }) {
  const recurring = useRecurring(circle.id)
  const refresh = useRefreshLedger(circle.id)
  const toast = useToast()
  const [open, setOpen] = useState<Open | null>(null)
  const [busyId, setBusyId] = useState<number | null>(null)
  const canSplit = circle.members.filter((m) => m.status === 'ACTIVE').length > 1

  async function toggle(template: Recurring) {
    setBusyId(template.id)
    try {
      if (template.status === 'ACTIVE') {
        await recurringApi.pause(circle.id, template.id)
        toast.show(`${template.description} is paused`)
      } else {
        await recurringApi.resume(circle.id, template.id)
        toast.show(`${template.description} is running again`)
      }
    } catch (error) {
      toast.show(messageOf(error))
    } finally {
      await refresh()
      setBusyId(null)
    }
  }

  async function remove(template: Recurring) {
    await recurringApi.remove(circle.id, template.id)
    await refresh()
    toast.show('Repeating expense deleted')
  }

  const addButton = canSplit && (
    <Button onClick={() => setOpen({ kind: 'add' })} icon={<Plus aria-hidden="true" className="size-4" />}>
      Add repeating expense
    </Button>
  )

  return (
    <>
      {recurring.isPending ? (
        <Card className="flex flex-col gap-4 px-5 py-5 sm:px-6" aria-busy="true">
          <Skeleton className="h-10 w-2/3" />
          <Skeleton className="h-10 w-1/2" />
        </Card>
      ) : recurring.isError ? (
        <ErrorState title="We couldn't load the repeating expenses." onRetry={() => recurring.refetch()} retrying={recurring.isFetching}>
          {messageOf(recurring.error)}
        </ErrorState>
      ) : recurring.data.length === 0 ? (
        <EmptyState title="No repeating expenses" action={addButton || undefined}>
          {canSplit
            ? 'Add rent, subscriptions or anything regular, and Barabar adds the expense for you each time it is due.'
            : 'Add a person to this circle first; then rent, subscriptions or anything regular can repeat by itself.'}
        </EmptyState>
      ) : (
        <>
          <div className="self-start">{addButton}</div>
          <Card className="overflow-hidden">
            <ul className="divide-y divide-line">
              {recurring.data.map((template) => {
                const status = statusOf(template)
                return (
                  <li key={template.id} className="flex flex-col gap-3 px-5 py-4 sm:px-6">
                    <div className="flex flex-wrap items-start justify-between gap-x-4 gap-y-1">
                      <div className="min-w-0">
                        <h2 className="break-words font-sans text-base font-semibold text-ink">{template.description}</h2>
                        <p className="text-sm text-ink-soft">
                          <span className="tabular">{formatMoney(template.amountMinor)}</span> ·{' '}
                          {FREQUENCY_LABELS[template.frequency]} ·{' '}
                          {template.paidBy.id === circle.yourMemberId ? 'you pay' : `${template.paidBy.displayName} pays`} ·{' '}
                          split between {template.participants.length}
                        </p>
                      </div>
                      <span className={cn('shrink-0 rounded-full px-2.5 py-0.5 text-xs font-semibold', status.tone)}>
                        {status.label}
                      </span>
                    </div>
                    <p className={cn('text-sm', template.needsAttention ? 'text-ink' : 'text-ink-soft')}>{whenText(template)}</p>
                    {template.canEdit && (
                      <div className="flex flex-wrap gap-2">
                        <Button variant="secondary" onClick={() => setOpen({ kind: 'edit', template })} aria-label={`Edit ${template.description}`}>
                          Edit
                        </Button>
                        {template.status !== 'ENDED' && (
                          <Button
                            variant="secondary"
                            loading={busyId === template.id}
                            onClick={() => void toggle(template)}
                            aria-label={`${template.status === 'ACTIVE' ? 'Pause' : 'Resume'} ${template.description}`}
                          >
                            {template.status === 'ACTIVE' ? 'Pause' : 'Resume'}
                          </Button>
                        )}
                        <Button variant="quiet" onClick={() => setOpen({ kind: 'delete', template })} aria-label={`Delete ${template.description}`}>
                          Delete
                        </Button>
                      </div>
                    )}
                  </li>
                )
              })}
            </ul>
          </Card>
        </>
      )}

      {open?.kind === 'add' && <ExpenseDialog circle={circle} startRepeating onClose={() => setOpen(null)} />}
      {open?.kind === 'edit' && (
        <ExpenseDialog
          key={`${open.template.id}-${open.template.version}`}
          circle={circle}
          template={open.template}
          onClose={() => setOpen(null)}
        />
      )}
      {open?.kind === 'delete' && (
        <ConfirmDialog
          open
          onOpenChange={(isOpen) => !isOpen && setOpen(null)}
          title={`Delete "${open.template.description}"?`}
          confirmLabel="Delete repeating expense"
          destructive
          onConfirm={() => remove(open.template)}
        >
          No more expenses will be added from it. The expenses it has already added stay where they are.
        </ConfirmDialog>
      )}
    </>
  )
}

/** A circle's repeating expenses: what repeats, when it is next due, and its state. */
export function RecurringPage() {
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
        <Link to={`/circles/${id}`} className="self-start rounded-sm text-sm font-semibold text-accent-ink underline underline-offset-4">
          {circle.data.name}
        </Link>
        <h1 className="break-words text-[28px] leading-[34px] lg:text-4xl lg:leading-[42px]">Repeating expenses</h1>
        <p className="max-w-prose text-ink-soft">
          For costs that come round again, like rent or a subscription. Each time one is due, Barabar adds the expense
          and splits it the same way.
        </p>
      </header>
      <RecurringList circle={circle.data} />
    </div>
  )
}
