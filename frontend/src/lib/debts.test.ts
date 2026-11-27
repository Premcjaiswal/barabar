import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { describe, expect, it } from 'vitest'
import { netBalances, simplify } from './debts'
import type { LedgerExpense, LedgerSettlement, Payment } from './debts'

interface Ledger {
  name: string
  members: number
  expenses: LedgerExpense[]
  settlements: LedgerSettlement[]
  expectedNet: Array<{ memberId: number; netMinor: number }>
  expectedPayments: Payment[]
}

// The very file the backend is tested with, through its real API (DebtVectorsTest.java).
const vectors = JSON.parse(
  readFileSync(resolve(__dirname, '../../../backend/src/test/resources/vectors/debt-vectors.json'), 'utf8'),
) as { ledgers: Ledger[] }

function asObject(net: Map<number, number>): Record<number, number> {
  return Object.fromEntries(net)
}

describe('balances and simplified debts: shared vectors', () => {
  it('has vectors to run, including every state of the landing page example', () => {
    expect(vectors.ledgers.length).toBeGreaterThanOrEqual(20)
    expect(vectors.ledgers.filter((l) => l.name.startsWith('demo: '))).toHaveLength(12)
  })

  it.each(vectors.ledgers)('$name', (ledger) => {
    const net = netBalances(ledger.expenses, ledger.settlements)
    expect(asObject(net)).toEqual(Object.fromEntries(ledger.expectedNet.map((row) => [row.memberId, row.netMinor])))

    // Same payments, in the same order, as the server's Debts.simplify.
    expect(simplify(net)).toEqual(ledger.expectedPayments)
  })
})

describe('balances and simplified debts: invariants', () => {
  /** A small deterministic generator, so a failure can be reproduced. */
  function generator(seed: number) {
    let state = seed
    return (max: number) => {
      state = (state * 1103515245 + 12345) % 2147483648
      return state % max
    }
  }

  it('net balances add up to zero and the payments settle them exactly, for 2,000 random ledgers', () => {
    const next = generator(20261126)
    for (let round = 0; round < 2000; round++) {
      const people = 2 + next(7)
      const ids = Array.from({ length: people }, (_, i) => i + 1)
      const expenses: LedgerExpense[] = Array.from({ length: 1 + next(8) }, () => {
        const among = ids.filter(() => next(3) > 0)
        return {
          paidByMemberId: ids[next(people)],
          amountMinor: 1 + next(5_000_000),
          splitType: 'EQUAL',
          participants: (among.length > 0 ? among : [ids[0]]).map((memberId) => ({ memberId, value: null })),
        }
      })
      const settlements: LedgerSettlement[] = Array.from({ length: next(4) }, () => {
        const from = ids[next(people)]
        const to = ids[(ids.indexOf(from) + 1 + next(people - 1)) % people]
        return { fromMemberId: from, toMemberId: to, amountMinor: 1 + next(100_000) }
      })

      const net = netBalances(expenses, settlements)
      expect([...net.values()].reduce((a, b) => a + b, 0)).toBe(0)

      const payments = simplify(net)
      expect(payments.length).toBeLessThanOrEqual(Math.max(0, net.size - 1))
      const after = new Map(net)
      for (const p of payments) {
        expect(p.amountMinor).toBeGreaterThan(0)
        expect(p.fromMemberId).not.toBe(p.toMemberId)
        after.set(p.fromMemberId, (after.get(p.fromMemberId) ?? 0) + p.amountMinor)
        after.set(p.toMemberId, (after.get(p.toMemberId) ?? 0) - p.amountMinor)
      }
      expect([...after.values()].every((v) => v === 0)).toBe(true)
    }
  })

  it('refuses balances that do not add up to zero', () => {
    expect(() => simplify(new Map([[1, 500], [2, -400]]))).toThrow(/add up to zero/)
  })

  it('needs no payments when everyone is square', () => {
    expect(simplify(new Map())).toEqual([])
    expect(netBalances([]).size).toBe(0)
  })
})
