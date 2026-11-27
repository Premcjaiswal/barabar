import { useInfiniteQuery, useQueryClient } from '@tanstack/react-query'
import { api } from '../../lib/api'
import type { SplitType } from '../../lib/split'
import { circleKeys } from '../circles/api'
import type { MemberBrief } from '../circles/api'

export const CATEGORIES = ['FOOD', 'TRAVEL', 'HOME', 'SHOPPING', 'ENTERTAINMENT', 'OTHER'] as const
export type Category = (typeof CATEGORIES)[number]

export const CATEGORY_LABELS: Record<Category, string> = {
  FOOD: 'Food & drinks',
  TRAVEL: 'Travel',
  HOME: 'Home',
  SHOPPING: 'Shopping',
  ENTERTAINMENT: 'Entertainment',
  OTHER: 'Other',
}

export interface ExpenseSplit {
  memberId: number
  displayName: string
  shareMinor: number
  splitValue: number | null
}

export interface Expense {
  id: number
  circleId: number
  circleName: string
  description: string
  amountMinor: number
  paidBy: MemberBrief
  category: Category
  expenseDate: string
  note: string | null
  splitType: SplitType
  /** The repeating expense that created this one, or null. */
  recurringId: number | null
  splits: ExpenseSplit[]
  yourShareMinor: number
  /** What you lent (positive) or borrowed (negative) through this expense. */
  yourNetMinor: number
  createdBy: MemberBrief
  canEdit: boolean
  version: number
  createdAt: string
  updatedAt: string
  deletedAt: string | null
}

/** What the form sends. There is no share field: the server computes shares itself. */
export interface ExpenseInput {
  description: string
  amountMinor: number
  paidByMemberId: number
  category: Category
  expenseDate: string
  note: string | null
  splitType: SplitType
  participants: Array<{ memberId: number; value: number | null }>
}

/** What a list may be narrowed by. An empty string or null means "do not filter on this". */
export interface ExpenseFilters {
  q: string
  category: Category | null
  from: string
  to: string
  includeDeleted: boolean
}

export const NO_FILTERS: ExpenseFilters = { q: '', category: null, from: '', to: '', includeDeleted: false }

/** One circle's expenses, or everything across the viewer's circles. */
export type ExpenseScope = number | 'all'

interface Page<T> {
  items: T[]
  page: number
  size: number
  totalItems: number
  totalPages: number
}

const PAGE_SIZE = 20

export const expenseKeys = {
  /** Everything about expenses, in every scope. */
  everything: ['expenses'] as const,
  scope: (scope: ExpenseScope) => ['expenses', scope] as const,
  list: (scope: ExpenseScope, filters: ExpenseFilters) => ['expenses', scope, 'list', filters] as const,
}

function listUrl(scope: ExpenseScope, filters: ExpenseFilters, page: number): string {
  const query = new URLSearchParams({ page: String(page), size: String(PAGE_SIZE), includeDeleted: String(filters.includeDeleted) })
  if (filters.q.trim() !== '') query.set('q', filters.q.trim())
  if (filters.category) query.set('category', filters.category)
  if (filters.from) query.set('from', filters.from)
  if (filters.to) query.set('to', filters.to)
  return `${scope === 'all' ? '/expenses' : `/circles/${scope}/expenses`}?${query}`
}

export function useExpenses(scope: ExpenseScope, filters: ExpenseFilters) {
  return useInfiniteQuery({
    queryKey: expenseKeys.list(scope, filters),
    queryFn: ({ pageParam, signal }) => api.get<Page<Expense>>(listUrl(scope, filters, pageParam), signal),
    initialPageParam: 0,
    getNextPageParam: (last) => (last.page + 1 < last.totalPages ? last.page + 1 : undefined),
    // While a new search loads, keep showing the previous results instead of flashing a skeleton.
    placeholderData: (previous) => previous,
  })
}

/**
 * After any change to a circle's ledger (an expense, a settlement, the simplify setting):
 * every expense list, that circle's balances and recorded payments, the circle summaries,
 * the overview, the activity timeline, insights and that circle's repeating expenses are all out of date. The balance keys are defined
 * in features/balances/api.ts, the others in features/overview and features/activity.
 */
export function useRefreshLedger(circleId: number) {
  const queryClient = useQueryClient()
  return () =>
    Promise.all([
      queryClient.invalidateQueries({ queryKey: expenseKeys.everything }),
      queryClient.invalidateQueries({ queryKey: ['balances', circleId] }),
      queryClient.invalidateQueries({ queryKey: ['settlements', circleId] }),
      queryClient.invalidateQueries({ queryKey: circleKeys.all }),
      queryClient.invalidateQueries({ queryKey: ['overview'] }),
      queryClient.invalidateQueries({ queryKey: ['activity'] }),
      queryClient.invalidateQueries({ queryKey: ['insights'] }),
      queryClient.invalidateQueries({ queryKey: ['recurring', circleId] }),
    ])
}

export const expensesApi = {
  /**
   * `idempotencyKey` is made once per open form. If the request is sent twice (a double
   * click, a retry after a lost reply) the server returns the first expense, not a second.
   */
  create: (circleId: number, input: ExpenseInput, idempotencyKey: string) =>
    api.post<Expense>(`/circles/${circleId}/expenses`, input, { 'Idempotency-Key': idempotencyKey }),
  update: (circleId: number, expenseId: number, input: ExpenseInput, version: number) =>
    api.put<Expense>(`/circles/${circleId}/expenses/${expenseId}`, { ...input, version }),
  remove: (circleId: number, expenseId: number) => api.delete<void>(`/circles/${circleId}/expenses/${expenseId}`),
  restore: (circleId: number, expenseId: number) =>
    api.post<Expense>(`/circles/${circleId}/expenses/${expenseId}/restore`),
}
