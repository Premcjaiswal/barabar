import { formatMoney } from '../../lib/money'
import type { Expense } from './api'

/**
 * Whether the viewer paid for this expense. The response does not say so directly, but it
 * follows exactly from what it does say: what you lent is what you paid minus your share,
 * so the two add up to the full amount only if you paid it.
 */
export function paidByYou(expense: Expense): boolean {
  return expense.yourNetMinor + expense.yourShareMinor === expense.amountMinor
}

export function payerName(expense: Expense): string {
  return paidByYou(expense) ? 'You' : expense.paidBy.displayName
}

/** "You paid ₹4,800.00" or "Rohit paid ₹4,800.00". */
export function paidByText(expense: Expense): string {
  return `${payerName(expense)} paid ${formatMoney(expense.amountMinor)}`
}
