import type { MemberBrief } from '../circles/api'
import type { Debt } from './api'

/**
 * A payment as a sentence from the viewer's side: "Rohit pays you", "You pay Asha",
 * "Meera pays Rohit". `tense` picks "pays" (still to do) or "paid" (recorded).
 */
export function paymentSentence(
  from: MemberBrief,
  to: MemberBrief,
  yourMemberId: number,
  tense: 'present' | 'past' = 'present',
): string {
  if (from.id === yourMemberId) return `You ${tense === 'past' ? 'paid' : 'pay'} ${to.displayName}`
  const verb = tense === 'past' ? 'paid' : 'pays'
  return `${from.displayName} ${verb} ${to.id === yourMemberId ? 'you' : to.displayName}`
}

/** Debts with the viewer's own first, otherwise in the order the server gave them. */
export function yoursFirst(debts: Debt[]): Debt[] {
  return [...debts.filter((d) => d.involvesYou), ...debts.filter((d) => !d.involvesYou)]
}
