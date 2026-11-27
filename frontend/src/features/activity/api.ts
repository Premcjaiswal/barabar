import { useInfiniteQuery } from '@tanstack/react-query'
import { api } from '../../lib/api'

export type ActivityType =
  | 'CIRCLE_CREATED'
  | 'CIRCLE_UPDATED'
  | 'MEMBER_ADDED'
  | 'MEMBER_JOINED'
  | 'MEMBER_RENAMED'
  | 'MEMBER_ROLE_CHANGED'
  | 'MEMBER_LEFT'
  | 'MEMBER_REMOVED'
  | 'EXPENSE_ADDED'
  | 'EXPENSE_UPDATED'
  | 'EXPENSE_DELETED'
  | 'EXPENSE_RESTORED'
  | 'SETTLEMENT_RECORDED'
  | 'SETTLEMENT_DELETED'
  | 'SETTLEMENT_RESTORED'
  | 'RECURRING_CREATED'
  | 'RECURRING_UPDATED'
  | 'RECURRING_PAUSED'
  | 'RECURRING_RESUMED'
  | 'RECURRING_ENDED'
  | 'RECURRING_NEEDS_ATTENTION'
  | 'RECURRING_DELETED'

export interface Activity {
  id: number
  circleId: number
  circleName: string
  /** Later versions of the server may send types this build does not know; they are shown generically. */
  type: ActivityType | (string & {})
  /** Null for something the system did. */
  actor: { id: number; displayName: string; isYou: boolean } | null
  entityType: 'CIRCLE' | 'MEMBER' | 'EXPENSE' | 'SETTLEMENT' | 'RECURRING' | (string & {}) | null
  entityId: number | null
  /** A snapshot taken when it happened; which fields it has depends on the type. */
  details: Record<string, string | number | boolean | null>
  canRestore: boolean
  createdAt: string
}

interface ActivityPage {
  items: Activity[]
  nextBefore: number | null
}

const PAGE_SIZE = 30

/** `circleId` null means every circle. Everything under ['activity'] is invalidated by any write. */
export function useActivity(circleId: number | null) {
  return useInfiniteQuery({
    queryKey: ['activity', circleId ?? 'all'],
    queryFn: ({ pageParam, signal }) => {
      const base = circleId === null ? '/activity' : `/circles/${circleId}/activity`
      const cursor = pageParam === null ? '' : `&before=${pageParam}`
      return api.get<ActivityPage>(`${base}?limit=${PAGE_SIZE}${cursor}`, signal)
    },
    initialPageParam: null as number | null,
    getNextPageParam: (last) => last.nextBefore ?? undefined,
  })
}
