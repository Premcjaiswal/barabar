import { Plus } from 'lucide-react'
import { useState } from 'react'
import { Link } from 'react-router-dom'
import { Button } from '../../components/Button'
import { ChoiceChips } from '../../components/ChoiceChips'
import { Dialog } from '../../components/Dialog'
import { TextField } from '../../components/Field'
import { Amount, Card, EmptyState, ErrorState, LedgerRow, Skeleton } from '../../components/primitives'
import { useToast } from '../../components/Toast'
import { formatDate, formatDay } from '../../lib/dates'
import { formatMoney } from '../../lib/money'
import { useDebounced } from '../../lib/useDebounced'
import { useCircle } from '../circles/api'
import type { CircleDetail } from '../circles/api'
import { messageOf } from '../circles/helpers'
import { ConfirmDialog } from '../circles/parts'
import { CATEGORIES, CATEGORY_LABELS, expensesApi, useExpenses, useRefreshLedger } from './api'
import type { Category, Expense, ExpenseFilters } from './api'
import { ExpenseDialog } from './ExpenseDialog'
import { ExpenseRowBody, YourEffect } from './rows'
import { payerName } from './wording'

const SPLIT_LABELS = { EQUAL: 'Split equally', EXACT: 'Split by exact amounts', PERCENT: 'Split by percentage', SHARES: 'Split by shares' }

const CATEGORY_OPTIONS: Array<{ value: Category | 'ALL'; label: string }> = [
  { value: 'ALL', label: 'All' },
  ...CATEGORIES.map((c) => ({ value: c, label: CATEGORY_LABELS[c] })),
]

function ExpenseRow({ expense, showCircle, onOpen, onRestore, restoring }: {
  expense: Expense
  showCircle: boolean
  onOpen: () => void
  onRestore: () => void
  restoring: boolean
}) {
  if (expense.deletedAt !== null) {
    return (
      <li className="flex items-center gap-3 px-5 py-3 sm:px-6">
        <ExpenseRowBody expense={expense} showCircle={showCircle} />
        {expense.canEdit ? (
          <Button variant="secondary" onClick={onRestore} loading={restoring} aria-label={`Restore ${expense.description}`}>
            Restore
          </Button>
        ) : (
          <span className="text-sm text-ink-soft">Deleted</span>
        )}
      </li>
    )
  }
  return (
    <li>
      <button
        type="button"
        onClick={onOpen}
        className="flex w-full items-center gap-3 px-5 py-3 transition-colors duration-150 hover:bg-sunken/60 sm:px-6"
      >
        <ExpenseRowBody expense={expense} showCircle={showCircle} />
        <span className="shrink-0 text-right">
          <YourEffect expense={expense} />
        </span>
      </button>
    </li>
  )
}

/** The full breakdown of one expense, with Edit and Delete for those allowed. */
function ExpenseDetailDialog({ expense, circle, onClose, onEdit, onDelete }: {
  expense: Expense
  circle: CircleDetail
  onClose: () => void
  onEdit: () => void
  onDelete: () => void
}) {
  return (
    <Dialog
      open
      onOpenChange={(open) => !open && onClose()}
      title={expense.description}
      description={`${formatDate(expense.expenseDate)} · ${CATEGORY_LABELS[expense.category]}`}
      footer={
        expense.canEdit ? (
          <>
            <Button variant="destructive" onClick={onDelete}>
              Delete
            </Button>
            <Button variant="secondary" onClick={onEdit}>
              Edit
            </Button>
          </>
        ) : undefined
      }
    >
      <div className="flex flex-col gap-5">
        <div>
          <p className="tabular font-display text-[40px] leading-[44px] text-ink">{formatMoney(expense.amountMinor)}</p>
          <p className="mt-1 text-ink-soft">
            {payerName(expense)} paid · {SPLIT_LABELS[expense.splitType]}
          </p>
        </div>

        <section aria-labelledby="shares-heading">
          <h3 id="shares-heading" className="text-sm font-semibold text-ink">
            Shares
          </h3>
          <div className="divide-y divide-line">
            {expense.splits.map((split) => (
              <LedgerRow
                key={split.memberId}
                label={split.memberId === circle.yourMemberId ? 'You' : split.displayName}
                value={<Amount minor={split.shareMinor} />}
              />
            ))}
          </div>
        </section>

        {expense.note && (
          <section>
            <h3 className="text-sm font-semibold text-ink">Note</h3>
            <p className="mt-1 whitespace-pre-wrap break-words text-ink">{expense.note}</p>
          </section>
        )}

        <p className="text-sm text-ink-soft">
          Added by {expense.createdBy.id === circle.yourMemberId ? 'you' : expense.createdBy.displayName} on{' '}
          {formatDate(expense.createdAt)}
          {expense.version > 0 && `, edited ${formatDate(expense.updatedAt)}`}.
          {!expense.canEdit && ' Only the person who added it or an admin can change it.'}
          {expense.recurringId !== null && ' It was added automatically because it repeats.'}
        </p>
      </div>
    </Dialog>
  )
}

type Open = { kind: 'add' } | { kind: 'detail'; id: number } | { kind: 'edit'; id: number } | { kind: 'delete'; id: number }

interface ExpenseSectionProps {
  /** The circle whose expenses to show. Leave out to show every circle's. */
  circle?: CircleDetail
  /**
   * 'embedded' is the section on a circle's page: search, category and a link to the full list.
   * 'page' is a list page of its own, which adds the date range.
   */
  variant?: 'embedded' | 'page'
}

/** A list of expenses grouped by day, with search and filters, and everything that can be done to an expense. */
export function ExpenseSection({ circle, variant = 'embedded' }: ExpenseSectionProps) {
  const toast = useToast()
  const [search, setSearch] = useState('')
  const [category, setCategory] = useState<Category | 'ALL'>('ALL')
  const [from, setFrom] = useState('')
  const [to, setTo] = useState('')
  const [showDeleted, setShowDeleted] = useState(false)
  const [open, setOpen] = useState<Open | null>(null)
  const [restoringId, setRestoringId] = useState<number | null>(null)

  // Typing searches by itself, a moment after the last keystroke.
  const q = useDebounced(search.trim())
  const filters: ExpenseFilters = { q, category: category === 'ALL' ? null : category, from, to, includeDeleted: showDeleted }
  const filtering = search.trim() !== '' || category !== 'ALL' || from !== '' || to !== ''
  const expenses = useExpenses(circle?.id ?? 'all', filters)

  const all = expenses.data?.pages.flatMap((page) => page.items) ?? []
  const total = expenses.data?.pages[0]?.totalItems ?? 0
  const selected = open && open.kind !== 'add' ? all.find((e) => e.id === open.id) : undefined

  // Acting on an expense needs its circle's people. On a circle's page that is the circle
  // given; in the all-circles list it is loaded when an expense is opened.
  const selectedCircleId = circle?.id ?? selected?.circleId ?? 0
  const loadedCircle = useCircle(circle ? 0 : selectedCircleId)
  const actingCircle = circle ?? loadedCircle.data
  const refresh = useRefreshLedger(selectedCircleId)

  // Group consecutive expenses that share a date; the server already sorts newest first.
  const days: Array<{ date: string; items: Expense[] }> = []
  for (const expense of all) {
    const last = days[days.length - 1]
    if (last && last.date === expense.expenseDate) last.items.push(expense)
    else days.push({ date: expense.expenseDate, items: [expense] })
  }

  function clearFilters() {
    setSearch('')
    setCategory('ALL')
    setFrom('')
    setTo('')
  }

  async function restore(expense: Expense) {
    setRestoringId(expense.id)
    try {
      await expensesApi.restore(expense.circleId, expense.id)
      await refresh()
      toast.show('Expense restored')
    } catch (error) {
      toast.show(messageOf(error))
    } finally {
      setRestoringId(null)
    }
  }

  async function remove(expense: Expense) {
    await expensesApi.remove(expense.circleId, expense.id)
    await refresh()
    setOpen(null)
    toast.show('Expense deleted', { label: 'Undo', onClick: () => void restore(expense) })
  }

  const dateError = from !== '' && to !== '' && to < from ? "The end date can't be before the start date." : undefined

  return (
    <section className="flex flex-col gap-4" aria-labelledby="expenses-heading">
      <div className="flex flex-wrap items-center justify-between gap-3">
        {variant === 'embedded' ? (
          <h2 id="expenses-heading" className="text-2xl leading-[30px]">
            Expenses
          </h2>
        ) : (
          <h2 id="expenses-heading" className="sr-only">
            Expenses
          </h2>
        )}
        {circle && (
          <Button onClick={() => setOpen({ kind: 'add' })} icon={<Plus aria-hidden="true" className="size-4" />}>
            Add expense
          </Button>
        )}
      </div>

      {/* Nothing to search until there is at least one expense, unless a filter is what emptied the list. */}
      {(all.length > 0 || filtering || showDeleted) && (
        <div className="flex flex-col gap-4">
          <TextField
            label="Search"
            type="search"
            placeholder="Dinner, taxi, rent…"
            maxLength={60}
            value={search}
            onChange={(e) => setSearch(e.target.value)}
            autoComplete="off"
          />
          <ChoiceChips label="Category" value={category} onChange={setCategory} options={CATEGORY_OPTIONS} />
          {variant === 'page' && (
            <div className="grid grid-cols-2 gap-3">
              <TextField label="From" type="date" min="2000-01-01" value={from} onChange={(e) => setFrom(e.target.value)} />
              <TextField
                label="To"
                type="date"
                min="2000-01-01"
                value={to}
                onChange={(e) => setTo(e.target.value)}
                error={dateError}
              />
            </div>
          )}
        </div>
      )}

      {expenses.isPending ? (
        <Card className="flex flex-col gap-4 px-5 py-5 sm:px-6" aria-busy="true">
          <Skeleton className="h-10 w-2/3" />
          <Skeleton className="h-10 w-1/2" />
        </Card>
      ) : expenses.isError ? (
        <ErrorState title="We couldn't load the expenses." onRetry={() => expenses.refetch()} retrying={expenses.isFetching}>
          {messageOf(expenses.error)}
        </ErrorState>
      ) : all.length === 0 ? (
        filtering ? (
          <EmptyState
            title="No expenses match"
            action={
              <Button variant="secondary" onClick={clearFilters}>
                Clear filters
              </Button>
            }
          >
            Try a different word, category or date.
          </EmptyState>
        ) : circle ? (
          <EmptyState title={showDeleted ? 'No expenses, deleted or otherwise' : 'Nothing to split yet'}>
            Add the first expense and Barabar works out everyone's share.
          </EmptyState>
        ) : (
          <EmptyState title="No expenses yet">Expenses from all your circles will be listed here.</EmptyState>
        )
      ) : (
        <div className="flex flex-col gap-5">
          {days.map((day) => (
            <div key={day.date} className="flex flex-col gap-2">
              <h3 className="text-xs font-semibold uppercase tracking-[0.06em] text-ink-soft">{formatDay(day.date)}</h3>
              <Card className="overflow-hidden">
                <ul className="divide-y divide-line">
                  {day.items.map((expense) => (
                    <ExpenseRow
                      key={expense.id}
                      expense={expense}
                      showCircle={!circle}
                      onOpen={() => setOpen({ kind: 'detail', id: expense.id })}
                      onRestore={() => void restore(expense)}
                      restoring={restoringId === expense.id}
                    />
                  ))}
                </ul>
              </Card>
            </div>
          ))}
          {expenses.hasNextPage && (
            <Button variant="secondary" onClick={() => void expenses.fetchNextPage()} loading={expenses.isFetchingNextPage}>
              Load more ({total - all.length} left)
            </Button>
          )}
        </div>
      )}

      <div className="flex flex-wrap items-center justify-between gap-x-6 gap-y-2">
        {circle && (all.length > 0 || showDeleted) && (
          <label className="flex cursor-pointer items-center gap-2.5 py-1 text-sm text-ink-soft">
            <input
              type="checkbox"
              checked={showDeleted}
              onChange={(e) => setShowDeleted(e.target.checked)}
              className="size-4 accent-accent"
            />
            Show deleted expenses
          </label>
        )}
        {circle && variant === 'embedded' && all.length > 0 && (
          <Link
            to={`/circles/${circle.id}/expenses`}
            className="rounded-sm py-1 text-sm font-semibold text-accent-ink underline underline-offset-4"
          >
            See all expenses
          </Link>
        )}
      </div>

      {circle && open?.kind === 'add' && <ExpenseDialog circle={circle} onClose={() => setOpen(null)} />}
      {actingCircle && open?.kind === 'detail' && selected && (
        <ExpenseDetailDialog
          expense={selected}
          circle={actingCircle}
          onClose={() => setOpen(null)}
          onEdit={() => setOpen({ kind: 'edit', id: selected.id })}
          onDelete={() => setOpen({ kind: 'delete', id: selected.id })}
        />
      )}
      {actingCircle && open?.kind === 'edit' && selected && (
        <ExpenseDialog
          key={`${selected.id}-${selected.version}`}
          circle={actingCircle}
          expense={selected}
          onClose={() => setOpen(null)}
        />
      )}
      {open?.kind === 'delete' && selected && (
        <ConfirmDialog
          open
          onOpenChange={(isOpen) => !isOpen && setOpen(null)}
          title={`Delete "${selected.description}"?`}
          confirmLabel="Delete expense"
          destructive
          onConfirm={() => remove(selected)}
        >
          It stops counting towards anyone's balance. You can bring it back from Activity, or with "Show deleted expenses"
          in its circle.
        </ConfirmDialog>
      )}
    </section>
  )
}
