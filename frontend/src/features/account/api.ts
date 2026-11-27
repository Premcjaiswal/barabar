import { useQuery } from '@tanstack/react-query'
import { api } from '../../lib/api'
import { todayIso } from '../../lib/dates'
import type { User } from '../auth/session'

/** What deleting the account would do, for the person to read before they confirm. */
export interface DeletionPreview {
  /** Circles where the person is not settled up. Positive: they are owed. Negative: they owe. */
  outstanding: Array<{ circleId: number; circleName: string; yourNetMinor: number }>
  /** Circles that would be left with nobody able to sign in. */
  circlesToBeDeleted: Array<{ id: number; name: string }>
  /** Circles whose admin role would pass to someone else. */
  adminTransfers: Array<{ circleId: number; circleName: string; newAdminName: string }>
}

export const accountApi = {
  /** A field left out is not changed; an empty phone number removes it. */
  update: (body: { name?: string; phone?: string }) => api.patch<User>('/me', body),
  changePassword: (body: { currentPassword?: string; newPassword: string }) => api.post<void>('/me/password', body),
  deletionPreview: () => api.get<DeletionPreview>('/me/deletion-preview'),
  remove: (body: { password?: string; confirm: string }) => api.delete<void>('/me', body),
}

/** Fetched fresh each time the dialog opens: balances may have changed a moment ago. */
export function useDeletionPreview(enabled: boolean) {
  return useQuery({
    queryKey: ['account', 'deletion-preview'],
    queryFn: accountApi.deletionPreview,
    enabled,
    staleTime: 0,
    gcTime: 0,
  })
}

/** Whether this server offers Google sign-in. Shares its cache entry with the sign-in button. */
export function useGoogleEnabled(): boolean {
  const config = useQuery({
    queryKey: ['public-config'],
    queryFn: () => api.get<{ googleClientId: string | null }>('/config'),
    staleTime: Infinity,
  })
  return Boolean(config.data?.googleClientId)
}

/** Fetches the caller's data as CSV and hands it to the browser as a file to save. */
export async function downloadExport(): Promise<void> {
  const csv = await api.getText('/me/export.csv')
  // Reading the response as text drops the byte-order mark; Excel needs it back to read the file as UTF-8.
  const url = URL.createObjectURL(new Blob(['﻿', csv], { type: 'text/csv;charset=utf-8' }))
  const link = document.createElement('a')
  link.href = url
  link.download = `barabar-export-${todayIso()}.csv`
  document.body.appendChild(link)
  link.click()
  link.remove()
  URL.revokeObjectURL(url)
}
