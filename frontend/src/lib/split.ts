/**
 * Works out each person's share of an expense, in the browser.
 *
 * This is a mirror of the server's SplitEngine (backend/src/main/java/com/barabar/split).
 * The server's result is the one that is saved; this exists so the expense form can show
 * shares as the user types, and so the landing-page demo can run without a server. Both
 * implementations run the same vectors (backend/src/test/resources/vectors/split-vectors.json).
 *
 * Amounts are whole paise. The arithmetic uses BigInt, because amount x weight can exceed
 * the range in which JavaScript numbers are exact.
 */

export type SplitType = 'EQUAL' | 'EXACT' | 'PERCENT' | 'SHARES'

export interface Participant {
  memberId: number
  /** Nothing for EQUAL; paise for EXACT; basis points for PERCENT; hundredths of a share for SHARES. */
  value: number | null
}

export interface Share {
  memberId: number
  shareMinor: number
  splitValue: number | null
}

export class SplitError extends Error {
  constructor(message: string) {
    super(message)
    this.name = 'SplitError'
  }
}

export const MAX_AMOUNT_MINOR = 10_000_000_000
export const MAX_PARTICIPANTS = 50
export const FULL_PERCENT = 10_000
export const MAX_SHARE_WEIGHT = 1_000_000

/**
 * Returns the non-zero shares in the order the participants were given. They always sum
 * to `amountMinor`. Throws {@link SplitError}, with a message meant for the user, when the
 * inputs break a rule.
 */
export function split(amountMinor: number, type: SplitType, participants: Participant[]): Share[] {
  if (!Number.isSafeInteger(amountMinor) || amountMinor < 1 || amountMinor > MAX_AMOUNT_MINOR) {
    throw new SplitError('The amount must be between ₹0.01 and ₹10,00,00,000.00.')
  }
  if (participants.length === 0) {
    throw new SplitError('Choose at least one person to split with.')
  }
  if (participants.length > MAX_PARTICIPANTS) {
    throw new SplitError(`An expense can be split among at most ${MAX_PARTICIPANTS} people.`)
  }
  if (new Set(participants.map((p) => p.memberId)).size !== participants.length) {
    throw new SplitError('Each person can appear only once in a split.')
  }

  let shares: number[]
  switch (type) {
    case 'EQUAL':
      if (participants.some((p) => p.value !== null)) {
        throw new SplitError('An equal split takes no amounts per person.')
      }
      shares = allocate(amountMinor, participants.map(() => 1), participants)
      break
    case 'EXACT': {
      const values = participants.map((p) => required(p, 'Enter an amount for each person.'))
      if (values.some((v) => v < 0 || v > amountMinor)) {
        throw new SplitError("Each person's amount must be between zero and the total.")
      }
      if (values.reduce((a, b) => a + b, 0) !== amountMinor) {
        throw new SplitError('The amounts must add up to the total.')
      }
      shares = values
      break
    }
    case 'PERCENT': {
      const values = participants.map((p) => required(p, 'Enter a percentage for each person.'))
      if (values.some((v) => v < 0 || v > FULL_PERCENT)) {
        throw new SplitError('Each percentage must be between 0 and 100.')
      }
      if (values.reduce((a, b) => a + b, 0) !== FULL_PERCENT) {
        throw new SplitError('The percentages must add up to 100.')
      }
      shares = allocate(amountMinor, values, participants)
      break
    }
    case 'SHARES': {
      const values = participants.map((p) => required(p, 'Enter the number of shares for each person.'))
      if (values.some((v) => v < 1 || v > MAX_SHARE_WEIGHT)) {
        throw new SplitError('Each person needs between 0.01 and 10,000 shares.')
      }
      shares = allocate(amountMinor, values, participants)
      break
    }
  }

  return participants
    .map((p, i) => ({ memberId: p.memberId, shareMinor: shares[i], splitValue: p.value }))
    .filter((s) => s.shareMinor > 0)
}

function required(participant: Participant, message: string): number {
  if (participant.value === null || !Number.isSafeInteger(participant.value)) {
    throw new SplitError(message)
  }
  return participant.value
}

/**
 * Largest-remainder allocation. Each person first gets their exact share rounded down; the
 * few paise left over go one each to those with the largest fractional part, and ties go
 * to the lower member id. The result does not depend on input order.
 */
function allocate(amount: number, weights: number[], participants: Participant[]): number[] {
  const total = weights.reduce((a, b) => a + BigInt(b), 0n)
  const big = BigInt(amount)
  const shares: number[] = []
  const fractions: bigint[] = []
  let assigned = 0
  for (const weight of weights) {
    const product = big * BigInt(weight)
    const share = Number(product / total)
    shares.push(share)
    fractions.push(product % total)
    assigned += share
  }

  const order = weights
    .map((_, i) => i)
    .sort((a, b) => {
      if (fractions[a] !== fractions[b]) return fractions[a] > fractions[b] ? -1 : 1
      return participants[a].memberId - participants[b].memberId
    })
  const leftover = amount - assigned
  for (let k = 0; k < leftover; k++) {
    shares[order[k]] += 1
  }
  return shares
}
