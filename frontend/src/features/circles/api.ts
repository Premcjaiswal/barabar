import { useQuery, useQueryClient } from '@tanstack/react-query'
import { api } from '../../lib/api'

export type Role = 'ADMIN' | 'MEMBER'
export type MemberStatus = 'ACTIVE' | 'LEFT' | 'REMOVED'

export const CIRCLE_ICONS = ['sun', 'home', 'plate', 'plane', 'heart', 'spark', 'cart', 'ticket'] as const
export type CircleIcon = (typeof CIRCLE_ICONS)[number]

export interface MemberBrief {
  id: number
  displayName: string
}

export interface Member {
  id: number
  displayName: string
  role: Role
  status: MemberStatus
  /** True for someone who can sign in. False for a person added by name, and for one who deleted their account. */
  hasAccount: boolean
  /** The person behind this row deleted their account; the row stays so balances do not change. */
  accountDeleted: boolean
  isYou: boolean
  invitePending: boolean
  joinedAt: string
}

interface CircleBase {
  id: number
  name: string
  description: string | null
  icon: string
  currency: string
  simplifyDebts: boolean
  memberCount: number
  yourNetMinor: number
  yourRole: Role
  version: number
}

export interface CircleSummary extends CircleBase {
  members: MemberBrief[]
}

export interface CircleDetail extends CircleBase {
  members: Member[]
  yourMemberId: number
}

export interface CreatedInvitation {
  inviteUrl: string
  expiresAt: string
}

export interface InvitationPreview {
  circleName: string
  invitedName: string
  invitedBy: string
  memberCount: number
}

export const circleKeys = {
  all: ['circles'] as const,
  list: () => ['circles', 'list'] as const,
  detail: (id: number) => ['circles', 'detail', id] as const,
}

export function useCircles() {
  return useQuery({
    queryKey: circleKeys.list(),
    queryFn: ({ signal }) => api.get<{ items: CircleSummary[] }>('/circles', signal).then((r) => r.items),
  })
}

export function useCircle(id: number) {
  return useQuery({
    queryKey: circleKeys.detail(id),
    queryFn: ({ signal }) => api.get<CircleDetail>(`/circles/${id}`, signal),
    enabled: Number.isInteger(id) && id > 0,
  })
}

/**
 * After any change to a circle or its people: the list, that circle's page, the overview,
 * the activity timeline and the all-circles expense list are out of date.
 */
export function useRefreshCircles() {
  const queryClient = useQueryClient()
  return () =>
    Promise.all([
      queryClient.invalidateQueries({ queryKey: circleKeys.all }),
      queryClient.invalidateQueries({ queryKey: ['overview'] }),
      queryClient.invalidateQueries({ queryKey: ['activity'] }),
      queryClient.invalidateQueries({ queryKey: ['expenses', 'all'] }),
      // Someone leaving pauses the repeating expenses they were part of.
      queryClient.invalidateQueries({ queryKey: ['recurring'] }),
      queryClient.invalidateQueries({ queryKey: ['insights'] }),
    ])
}

export const circlesApi = {
  create: (body: { name: string; description?: string; icon: string }) => api.post<CircleSummary>('/circles', body),
  update: (id: number, body: { name?: string; description?: string; icon?: string; simplifyDebts?: boolean; version: number }) =>
    api.patch<CircleDetail>(`/circles/${id}`, body),
  remove: (id: number, confirmName: string) => api.delete<void>(`/circles/${id}`, { confirmName }),
  addMember: (id: number, displayName: string) => api.post<Member>(`/circles/${id}/members`, { displayName }),
  updateMember: (id: number, memberId: number, body: { displayName?: string; role?: Role }) =>
    api.patch<Member>(`/circles/${id}/members/${memberId}`, body),
  removeMember: (id: number, memberId: number) => api.delete<void>(`/circles/${id}/members/${memberId}`),
  createInvitation: (id: number, memberId: number) =>
    api.post<CreatedInvitation>(`/circles/${id}/members/${memberId}/invitation`),
  revokeInvitation: (id: number, memberId: number) =>
    api.delete<void>(`/circles/${id}/members/${memberId}/invitation`),
  previewInvitation: (token: string) =>
    api.post<InvitationPreview>('/invitations/preview', { token }, undefined, { auth: false }),
  acceptInvitation: (token: string) => api.post<{ circleId: number }>('/invitations/accept', { token }),
}
