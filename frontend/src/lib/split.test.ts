import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { describe, expect, it } from 'vitest'
import { MAX_AMOUNT_MINOR, split, SplitError } from './split'
import type { Participant, SplitType } from './split'

interface Vector {
  name: string
  amountMinor: number
  splitType: SplitType
  participants: Participant[]
  expected?: Array<{ memberId: number; shareMinor: number }>
  expectedEach?: number
}

// The very file the Java engine is tested with. One source of truth for both implementations.
const vectors = JSON.parse(
  readFileSync(resolve(__dirname, '../../../backend/src/test/resources/vectors/split-vectors.json'), 'utf8'),
) as { valid: Vector[]; invalid: Vector[] }

function byMember(shares: Array<{ memberId: number; shareMinor: number }>): Record<number, number> {
  return Object.fromEntries(shares.map((s) => [s.memberId, s.shareMinor]))
}

describe('split engine: shared vectors', () => {
  it('has vectors to run', () => {
    expect(vectors.valid.length).toBeGreaterThanOrEqual(20)
    expect(vectors.invalid.length).toBeGreaterThanOrEqual(15)
  })

  it.each(vectors.valid)('$name', (vector) => {
    const shares = split(vector.amountMinor, vector.splitType, vector.participants)

    expect(shares.reduce((sum, s) => sum + s.shareMinor, 0)).toBe(vector.amountMinor)
    if (vector.expectedEach !== undefined) {
      expect(shares).toHaveLength(vector.participants.length)
      expect(shares.every((s) => s.shareMinor === vector.expectedEach)).toBe(true)
    } else {
      expect(byMember(shares)).toEqual(byMember(vector.expected!))
    }
  })

  it.each(vectors.invalid)('rejects: $name', (vector) => {
    expect(() => split(vector.amountMinor, vector.splitType, vector.participants)).toThrow(SplitError)
  })
})

describe('split engine: invariants', () => {
  /** A small deterministic generator, so a failure can be reproduced. */
  function generator(seed: number) {
    let state = seed
    return (max: number) => {
      state = (state * 1103515245 + 12345) % 2147483648
      return state % max
    }
  }

  it('random splits always add up exactly and do not depend on input order', () => {
    const next = generator(20261125)
    for (let run = 0; run < 3000; run++) {
      const amount =
        run % 3 === 0 ? 1 + next(200) : run % 3 === 1 ? 1 + next(10_000_000) : MAX_AMOUNT_MINOR - next(1000)
      const n = 1 + next(50)
      const participants: Participant[] = Array.from({ length: n }, (_, i) => ({
        memberId: 1000 + i,
        value: 1 + next(run % 2 === 0 ? 500 : 1_000_000),
      }))

      const shares = split(amount, 'SHARES', participants)
      expect(shares.reduce((sum, s) => sum + s.shareMinor, 0)).toBe(amount)
      expect(shares.every((s) => Number.isSafeInteger(s.shareMinor) && s.shareMinor > 0)).toBe(true)

      const reversed = split(amount, 'SHARES', [...participants].reverse())
      expect(byMember(reversed)).toEqual(byMember(shares))
    }
  })

  it('equal shares differ by at most one paisa', () => {
    const next = generator(7)
    for (let run = 0; run < 1000; run++) {
      const amount = 1 + next(5_000_000)
      const n = 1 + next(50)
      const shares = split(amount, 'EQUAL', Array.from({ length: n }, (_, i) => ({ memberId: i + 1, value: null })))
      const values = shares.map((s) => s.shareMinor)
      const min = shares.length === n ? Math.min(...values) : 0
      expect(Math.max(...values) - min).toBeLessThanOrEqual(1)
    }
  })

  it('stays exact where ordinary JavaScript numbers would not', () => {
    // 10^10 paise x 10^6 weight = 10^16, beyond Number.MAX_SAFE_INTEGER (about 9 x 10^15).
    const shares = split(MAX_AMOUNT_MINOR, 'SHARES', [
      { memberId: 1, value: 999_999 },
      { memberId: 2, value: 1_000_000 },
      { memberId: 3, value: 1 },
    ])
    expect(shares.reduce((sum, s) => sum + s.shareMinor, 0)).toBe(MAX_AMOUNT_MINOR)
    expect(byMember(shares)).toEqual({ 1: 4_999_995_000, 2: 5_000_000_000, 3: 5000 })
  })

  it('refuses non-integer input', () => {
    expect(() => split(100.5, 'EQUAL', [{ memberId: 1, value: null }])).toThrow(SplitError)
    expect(() => split(100, 'EXACT', [{ memberId: 1, value: 99.5 }, { memberId: 2, value: 0.5 }])).toThrow(SplitError)
  })
})
