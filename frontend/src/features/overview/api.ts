import { useQuery } from '@tanstack/react-query'
import { api } from '../../lib/api'
import type { CircleSummary } from '../circles/api'
import type { Expense } from '../expenses/api'

export interface Overview {
  owedToYouMinor: number
  youOweMinor: number
  yourShareThisMonthMinor: number
  /** YYYY-MM */
  month: string
  circles: CircleSummary[]
  recentExpenses: Expense[]
}

/** Invalidated by every write, through useRefreshLedger and useRefreshCircles. */
export function useOverview() {
  return useQuery({ queryKey: ['overview'], queryFn: ({ signal }) => api.get<Overview>('/overview', signal) })
}
