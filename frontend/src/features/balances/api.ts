import { useInfiniteQuery, useQuery } from '@tanstack/react-query'
import { api } from '../../lib/api'
import type { MemberBrief } from '../circles/api'

export interface MemberBalance {
  memberId: number
  displayName: string
  /** Positive: the circle owes them. Negative: they owe. */
  netMinor: number
  /** False for someone who has left but still has a balance in the ledger. */
  active: boolean
}

/** One payment that would reduce what is owed: `from` pays `to`. */
export interface Debt {
  from: MemberBrief
  to: MemberBrief
  amountMinor: number
  involvesYou: boolean
}

export interface Balances {
  currency: string
  /** The circle's setting. */
  simplifyDebts: boolean
  /** How `debts` was worked out. */
  mode: 'SIMPLIFIED' | 'PAIRWISE'
  members: MemberBalance[]
  debts: Debt[]
  yourNetMinor: number
}

export interface Settlement {
  id: number
  circleId: number
  from: MemberBrief
  to: MemberBrief
  amountMinor: number
  settledOn: string
  note: string | null
  createdBy: MemberBrief
  canDelete: boolean
  createdAt: string
}

export interface SettlementInput {
  fromMemberId: number
  toMemberId: number
  amountMinor: number
  settledOn: string
  note: string | null
}

interface Page<T> {
  items: T[]
  page: number
  size: number
  totalItems: number
  totalPages: number
}

const PAGE_SIZE = 10

/**
 * Query keys. `useRefreshLedger` (features/expenses/api.ts) invalidates everything under
 * ['balances', circleId] and ['settlements', circleId] after any change to the ledger.
 */
export const balanceKeys = {
  balances: (circleId: number) => ['balances', circleId] as const,
  settlements: (circleId: number) => ['settlements', circleId] as const,
}

export function useBalances(circleId: number) {
  return useQuery({
    queryKey: balanceKeys.balances(circleId),
    queryFn: ({ signal }) => api.get<Balances>(`/circles/${circleId}/balances`, signal),
  })
}

export function useSettlements(circleId: number) {
  return useInfiniteQuery({
    queryKey: balanceKeys.settlements(circleId),
    queryFn: ({ pageParam, signal }) =>
      api.get<Page<Settlement>>(`/circles/${circleId}/settlements?page=${pageParam}&size=${PAGE_SIZE}`, signal),
    initialPageParam: 0,
    getNextPageParam: (last) => (last.page + 1 < last.totalPages ? last.page + 1 : undefined),
  })
}

export const settlementsApi = {
  /**
   * `idempotencyKey` is made once per open form. If the request is sent twice (a double
   * click, a retry after a lost reply) the server returns the first payment, not a second.
   */
  create: (circleId: number, input: SettlementInput, idempotencyKey: string) =>
    api.post<Settlement>(`/circles/${circleId}/settlements`, input, { 'Idempotency-Key': idempotencyKey }),
  remove: (circleId: number, settlementId: number) =>
    api.delete<void>(`/circles/${circleId}/settlements/${settlementId}`),
  restore: (circleId: number, settlementId: number) =>
    api.post<Settlement>(`/circles/${circleId}/settlements/${settlementId}/restore`),
}
