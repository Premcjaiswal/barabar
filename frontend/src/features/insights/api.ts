import { useQuery } from '@tanstack/react-query'
import { api } from '../../lib/api'
import { todayIso } from '../../lib/dates'
import type { Category } from '../expenses/api'

export interface Insights {
  from: string
  to: string
  totalShareMinor: number
  /** All six categories, largest first. Basis points are hundredths of a percent and add up to 10000. */
  byCategory: Array<{ category: Category; shareMinor: number; basisPoints: number }>
  /** Every month in the range, oldest first, as YYYY-MM. */
  byMonth: Array<{ month: string; shareMinor: number }>
  byCircle: Array<{ circleId: number; circleName: string; shareMinor: number }>
}

export type RangeChoice = 'THIS_MONTH' | 'LAST_3' | 'LAST_6' | 'THIS_YEAR' | 'CUSTOM'

export const RANGE_OPTIONS: Array<{ value: RangeChoice; label: string }> = [
  { value: 'THIS_MONTH', label: 'This month' },
  { value: 'LAST_3', label: 'Last 3 months' },
  { value: 'LAST_6', label: 'Last 6 months' },
  { value: 'THIS_YEAR', label: 'This year' },
  { value: 'CUSTOM', label: 'Custom' },
]

function firstOfMonth(year: number, monthIndex: number): string {
  const date = new Date(year, monthIndex, 1)
  return `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}-01`
}

/** The dates a preset stands for, counting the current month as one of the months. */
export function presetRange(choice: Exclude<RangeChoice, 'CUSTOM'>, now: Date = new Date()): { from: string; to: string } {
  const to = todayIso(now)
  const year = now.getFullYear()
  const month = now.getMonth()
  switch (choice) {
    case 'THIS_MONTH':
      return { from: firstOfMonth(year, month), to }
    case 'LAST_3':
      return { from: firstOfMonth(year, month - 2), to }
    case 'LAST_6':
      return { from: firstOfMonth(year, month - 5), to }
    case 'THIS_YEAR':
      return { from: firstOfMonth(year, 0), to }
  }
}

/** Why a custom range cannot be used, or null if it can. The server applies the same rules. */
export function rangeProblem(from: string, to: string): string | null {
  if (from === '' || to === '') return 'Choose both dates.'
  if (to < from) return "The end date can't be before the start date."
  const limit = new Date(`${from}T00:00:00Z`)
  limit.setUTCMonth(limit.getUTCMonth() + 24)
  if (limit.toISOString().slice(0, 10) < to) return 'Choose a period of 24 months or less.'
  return null
}

/** Everything under ['insights'] is invalidated by any write. `circleId` null means every circle. */
export function useInsights(range: { from: string; to: string } | null, circleId: number | null) {
  return useQuery({
    queryKey: ['insights', range, circleId],
    queryFn: ({ signal }) => {
      const query = new URLSearchParams({ from: range!.from, to: range!.to })
      if (circleId !== null) query.set('circleId', String(circleId))
      return api.get<Insights>(`/insights?${query}`, signal)
    },
    enabled: range !== null,
    placeholderData: (previous) => previous,
  })
}
