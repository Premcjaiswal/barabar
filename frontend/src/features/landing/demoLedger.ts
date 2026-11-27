import type { LedgerExpense } from '../../lib/debts'

/**
 * The example on the landing page: four friends and three expenses from a weekend away.
 *
 * Every state the example can be in is also a ledger in the shared vectors
 * (backend/src/test/resources/vectors/debt-vectors.json, the ones named "demo: ..."), and
 * the backend is run on those same ledgers through its real API. landing.test.tsx checks
 * that what is defined here is exactly what those vectors hold.
 */
export const DEMO_PEOPLE = [
  { id: 1, name: 'Asha' },
  { id: 2, name: 'Rohit' },
  { id: 3, name: 'Meera' },
  { id: 4, name: 'Kabir' },
] as const

export type DemoExpenseKey = 'villa' | 'dinner' | 'train'
export type VillaSplit = 'equal' | 'shares'

const everyone = [1, 2, 3, 4]

function equally(memberIds: number[]) {
  return memberIds.map((memberId) => ({ memberId, value: null }))
}

export interface DemoExpense {
  key: DemoExpenseKey
  description: string
  amountMinor: number
  paidByMemberId: number
  /** Who shares it, in words, for the row's second line. */
  among: string
}

export const DEMO_EXPENSES: DemoExpense[] = [
  { key: 'villa', description: 'Villa for two nights', amountMinor: 1_200_000, paidByMemberId: 1, among: 'all four' },
  { key: 'dinner', description: 'Dinner at the shack', amountMinor: 400_000, paidByMemberId: 2, among: 'Asha, Rohit and Meera' },
  { key: 'train', description: 'Train tickets', amountMinor: 640_000, paidByMemberId: 3, among: 'all four' },
]

/** The villa by shares: Asha and Rohit took the bigger room, so 1.5 shares each to the others' 1. */
const VILLA_SHARES = [
  { memberId: 1, value: 150 },
  { memberId: 2, value: 150 },
  { memberId: 3, value: 100 },
  { memberId: 4, value: 100 },
]

/** The ledger for one state of the example: which expenses are in, and how the villa is split. */
export function demoLedger(included: ReadonlySet<DemoExpenseKey>, villaSplit: VillaSplit): LedgerExpense[] {
  const ledger: LedgerExpense[] = []
  for (const expense of DEMO_EXPENSES) {
    if (!included.has(expense.key)) continue
    const base = { paidByMemberId: expense.paidByMemberId, amountMinor: expense.amountMinor }
    if (expense.key === 'villa') {
      ledger.push(
        villaSplit === 'shares'
          ? { ...base, splitType: 'SHARES', participants: VILLA_SHARES }
          : { ...base, splitType: 'EQUAL', participants: equally(everyone) },
      )
    } else if (expense.key === 'dinner') {
      ledger.push({ ...base, splitType: 'EQUAL', participants: equally([1, 2, 3]) })
    } else {
      ledger.push({ ...base, splitType: 'EQUAL', participants: equally(everyone) })
    }
  }
  return ledger
}

export function demoName(memberId: number): string {
  return DEMO_PEOPLE.find((person) => person.id === memberId)?.name ?? 'Someone'
}
