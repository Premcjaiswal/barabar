/**
 * Balances and "who pays whom", in the browser.
 *
 * A small mirror of the server's arithmetic: the net-balance formula of MemberLedger and
 * the simplification of Debts (backend/src/main/java/com/barabar). In the app itself these
 * figures always come from the server. This exists for the example on the landing page,
 * which has no server to ask. Both sides are checked against the same vectors
 * (backend/src/test/resources/vectors/debt-vectors.json), so the example shows what the
 * app would show for the same expenses.
 *
 * Amounts are whole paise.
 */
import { split } from './split'
import type { Participant, SplitType } from './split'

export interface LedgerExpense {
  paidByMemberId: number
  amountMinor: number
  splitType: SplitType
  participants: Participant[]
}

export interface LedgerSettlement {
  fromMemberId: number
  toMemberId: number
  amountMinor: number
}

/** One payment that would reduce what is owed: `from` pays `to`. */
export interface Payment {
  fromMemberId: number
  toMemberId: number
  amountMinor: number
}

/**
 * Each member's net balance. Paying for an expense raises it, a share of an expense lowers
 * it, paying a settlement raises it and receiving one lowers it. Positive means the circle
 * owes them; negative means they owe. Members who are square are left out, and the values
 * always add up to zero.
 */
export function netBalances(expenses: LedgerExpense[], settlements: LedgerSettlement[] = []): Map<number, number> {
  const net = new Map<number, number>()
  const add = (memberId: number, delta: number) => net.set(memberId, (net.get(memberId) ?? 0) + delta)

  for (const expense of expenses) {
    add(expense.paidByMemberId, expense.amountMinor)
    for (const share of split(expense.amountMinor, expense.splitType, expense.participants)) {
      add(share.memberId, -share.shareMinor)
    }
  }
  for (const settlement of settlements) {
    add(settlement.fromMemberId, settlement.amountMinor)
    add(settlement.toMemberId, -settlement.amountMinor)
  }
  for (const [memberId, amount] of net) {
    if (amount === 0) net.delete(memberId)
  }
  return net
}

interface Open {
  memberId: number
  amountMinor: number
}

/** Takes out the largest amount; among equals, the lower member id. */
function takeLargest(open: Open[]): Open {
  let best = 0
  for (let i = 1; i < open.length; i++) {
    const a = open[i]
    const b = open[best]
    if (a.amountMinor > b.amountMinor || (a.amountMinor === b.amountMinor && a.memberId < b.memberId)) best = i
  }
  return open.splice(best, 1)[0]
}

/**
 * The simplified payments: repeatedly match the person owed the most with the person who
 * owes the most. Each payment brings at least one person to zero, so n people never need
 * more than n - 1 payments, and making all of them leaves everyone square.
 */
export function simplify(net: Map<number, number>): Payment[] {
  const creditors: Open[] = []
  const debtors: Open[] = []
  let sum = 0
  for (const [memberId, amount] of net) {
    sum += amount
    if (amount > 0) creditors.push({ memberId, amountMinor: amount })
    else if (amount < 0) debtors.push({ memberId, amountMinor: -amount })
  }
  if (sum !== 0) throw new Error(`Net balances must add up to zero, but add up to ${sum}`)

  const payments: Payment[] = []
  while (creditors.length > 0 && debtors.length > 0) {
    const creditor = takeLargest(creditors)
    const debtor = takeLargest(debtors)
    const pay = Math.min(creditor.amountMinor, debtor.amountMinor)
    payments.push({ fromMemberId: debtor.memberId, toMemberId: creditor.memberId, amountMinor: pay })
    if (creditor.amountMinor > pay) creditors.push({ memberId: creditor.memberId, amountMinor: creditor.amountMinor - pay })
    if (debtor.amountMinor > pay) debtors.push({ memberId: debtor.memberId, amountMinor: debtor.amountMinor - pay })
  }
  return payments
}
