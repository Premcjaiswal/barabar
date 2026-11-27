import { Clapperboard, House, Package, Plane, ShoppingBag, Utensils } from 'lucide-react'
import type { LucideIcon } from 'lucide-react'
import { createElement } from 'react'
import { Seal } from '../../components/primitives'
import { cn } from '../../lib/cn'
import { formatMoney } from '../../lib/money'
import type { Category, Expense } from './api'
import { paidByText } from './wording'

const CATEGORY_ICONS: Record<Category, LucideIcon> = {
  FOOD: Utensils,
  TRAVEL: Plane,
  HOME: House,
  SHOPPING: ShoppingBag,
  ENTERTAINMENT: Clapperboard,
  OTHER: Package,
}

/** How one expense affected the viewer, in words and colour: lent, borrowed, or not involved. */
export function YourEffect({ expense }: { expense: Expense }) {
  if (expense.yourNetMinor > 0) {
    return <span className="tabular text-sm font-semibold text-owed">you lent {formatMoney(expense.yourNetMinor)}</span>
  }
  if (expense.yourNetMinor < 0) {
    return <span className="tabular text-sm font-semibold text-owe">you borrowed {formatMoney(-expense.yourNetMinor)}</span>
  }
  return <span className="text-sm text-ink-soft">{expense.yourShareMinor > 0 ? 'your own share' : 'not involved'}</span>
}

/** The icon, description and "who paid" line of an expense row. `showCircle` adds the circle's name. */
export function ExpenseRowBody({ expense, showCircle = false }: { expense: Expense; showCircle?: boolean }) {
  const deleted = expense.deletedAt !== null
  return (
    <>
      <Seal tone="sand" size="sm">
        {createElement(CATEGORY_ICONS[expense.category], { className: 'size-4', strokeWidth: 1.5 })}
      </Seal>
      <div className="min-w-0 flex-1 text-left">
        <div className={cn('truncate text-base text-ink', deleted && 'text-ink-soft line-through')}>{expense.description}</div>
        <div className="truncate text-sm text-ink-soft">
          {showCircle && `${expense.circleName} · `}
          {paidByText(expense)}
        </div>
      </div>
    </>
  )
}
