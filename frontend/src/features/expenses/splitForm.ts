import { formatAmount, formatMoney, parseMoney } from '../../lib/money'
import { FULL_PERCENT, split, SplitError } from '../../lib/split'
import type { Participant, SplitType } from '../../lib/split'

/**
 * What the expense form knows about the split while it is being typed: who is included
 * and the text entered for each person. This module turns that into engine input, a live
 * preview of shares, and a one-line status such as "₹120.00 left to assign".
 *
 * Every per-person entry is a decimal with up to two places, so one parser serves all
 * three typed modes: rupees -> paise, percent -> basis points, shares -> hundredths.
 */
export interface SplitDraft {
  type: SplitType
  /** Member ids ticked in the list, in display order. */
  included: number[]
  /** The text typed for each member (exact amount, percentage or number of shares). */
  entries: Record<number, string>
}

export interface SplitPreview {
  /** Engine input, or null while something typed is not a valid number. */
  participants: Participant[] | null
  /** Each included member's share in paise. Empty while the split is not valid. */
  shares: Record<number, number>
  valid: boolean
  /** A short status for the footer, or null when there is nothing to say. */
  status: string | null
  /** Whether the status describes a problem (shown in the warning colour). */
  problem: boolean
}

function valueFor(type: SplitType, text: string | undefined): number | null | 'invalid' {
  if (type === 'EQUAL') return null
  const trimmed = (text ?? '').trim()
  if (trimmed === '') return type === 'SHARES' ? 'invalid' : 0
  return parseMoney(trimmed) ?? 'invalid'
}

/** "12.5" from 1250, "30" from 3000: a percentage or share count without trailing zeros. */
export function formatHundredths(value: number): string {
  return formatAmount(value).replace(/,/g, '').replace(/\.00$/, '').replace(/(\.\d)0$/, '$1')
}

export function previewSplit(amountMinor: number | null, draft: SplitDraft): SplitPreview {
  const none: SplitPreview = { participants: null, shares: {}, valid: false, status: null, problem: false }
  if (draft.included.length === 0) {
    return { ...none, status: 'Choose at least one person to split with.', problem: true }
  }

  const values = draft.included.map((memberId) => valueFor(draft.type, draft.entries[memberId]))
  if (values.some((v) => v === 'invalid')) {
    const what = draft.type === 'EXACT' ? 'an amount' : draft.type === 'PERCENT' ? 'a percentage' : 'a number of shares'
    return { ...none, status: `Enter ${what} for each person.`, problem: true }
  }
  const participants = draft.included.map((memberId, i) => ({ memberId, value: values[i] as number | null }))
  if (amountMinor === null || amountMinor <= 0) {
    return { ...none, participants }
  }

  // Say how far off the entries are before the engine rejects them outright.
  const total = participants.reduce((sum, p) => sum + (p.value ?? 0), 0)
  if (draft.type === 'EXACT' && total !== amountMinor) {
    const difference = amountMinor - total
    return {
      ...none,
      participants,
      status: difference > 0 ? `${formatMoney(difference)} left to assign` : `Over by ${formatMoney(-difference)}`,
      problem: true,
    }
  }
  if (draft.type === 'PERCENT' && total !== FULL_PERCENT) {
    const difference = FULL_PERCENT - total
    return {
      ...none,
      participants,
      status: difference > 0 ? `${formatHundredths(difference)}% left to assign` : `Over by ${formatHundredths(-difference)}%`,
      problem: true,
    }
  }

  try {
    const shares = Object.fromEntries(split(amountMinor, draft.type, participants).map((s) => [s.memberId, s.shareMinor]))
    return { participants, shares, valid: true, status: null, problem: false }
  } catch (error) {
    if (error instanceof SplitError) return { ...none, participants, status: error.message, problem: true }
    throw error
  }
}
