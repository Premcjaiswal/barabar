import { useQuery } from '@tanstack/react-query'
import { api } from '../../lib/api'
import type { SplitType } from '../../lib/split'
import type { MemberBrief } from '../circles/api'
import type { Category } from '../expenses/api'

export type Frequency = 'WEEKLY' | 'MONTHLY'
export type RecurringStatus = 'ACTIVE' | 'PAUSED' | 'ENDED'

export const FREQUENCY_LABELS: Record<Frequency, string> = { WEEKLY: 'Weekly', MONTHLY: 'Monthly' }

/** A repeating expense: an expense without a date, plus a schedule. */
export interface Recurring {
  id: number
  circleId: number
  description: string
  amountMinor: number
  paidBy: MemberBrief
  category: Category
  note: string | null
  splitType: SplitType
  participants: Array<{ memberId: number; displayName: string; value: number | null }>
  frequency: Frequency
  startDate: string
  endDate: string | null
  /** The date of the next expense it will create, while it is active. */
  nextRunDate: string
  status: RecurringStatus
  /** True when the system paused it because someone in it has left the circle. */
  needsAttention: boolean
  createdBy: MemberBrief
  canEdit: boolean
  version: number
}

export interface RecurringInput {
  description: string
  amountMinor: number
  paidByMemberId: number
  category: Category
  note: string | null
  splitType: SplitType
  participants: Array<{ memberId: number; value: number | null }>
  frequency: Frequency
  /** Used when creating. A schedule that already exists keeps its dates. */
  startDate?: string
  endDate: string | null
}

/** Everything under ['recurring'] is invalidated by any change to a circle or its ledger. */
export const recurringKeys = {
  circle: (circleId: number) => ['recurring', circleId] as const,
}

export function useRecurring(circleId: number) {
  return useQuery({
    queryKey: recurringKeys.circle(circleId),
    queryFn: ({ signal }) => api.get<{ items: Recurring[] }>(`/circles/${circleId}/recurring`, signal).then((r) => r.items),
    enabled: Number.isInteger(circleId) && circleId > 0,
  })
}

export const recurringApi = {
  create: (circleId: number, input: RecurringInput) => api.post<Recurring>(`/circles/${circleId}/recurring`, input),
  update: (circleId: number, id: number, input: RecurringInput, version: number) =>
    api.put<Recurring>(`/circles/${circleId}/recurring/${id}`, { ...input, version }),
  pause: (circleId: number, id: number) => api.post<Recurring>(`/circles/${circleId}/recurring/${id}/pause`),
  resume: (circleId: number, id: number) => api.post<Recurring>(`/circles/${circleId}/recurring/${id}/resume`),
  remove: (circleId: number, id: number) => api.delete<void>(`/circles/${circleId}/recurring/${id}`),
}
