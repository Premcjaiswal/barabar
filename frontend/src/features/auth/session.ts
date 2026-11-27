import { API_BASE, http } from '../../lib/api'

export interface User {
  id: number
  name: string
  email: string
  emailVerified: boolean
  phone: string | null
  hasPassword: boolean
  googleLinked: boolean
  createdAt: string
}

export interface SignInResponse {
  accessToken: string
  expiresIn: number
  user: User
}

/**
 * The access token is kept in this module's memory and nowhere else: not localStorage,
 * not sessionStorage, not a readable cookie. A page reload loses it on purpose, and the
 * session is restored from the HttpOnly refresh cookie that scripts cannot read.
 */
let accessToken: string | null = null

export function getAccessToken(): string | null {
  return accessToken
}

export function setAccessToken(token: string | null): void {
  accessToken = token
}

/** Headers the server requires on the two endpoints that read the refresh cookie. */
const COOKIE_ENDPOINT_HEADERS = { 'X-Requested-With': 'XMLHttpRequest' }

async function requestRefresh(): Promise<SignInResponse | null> {
  try {
    const response = await http<SignInResponse>(`${API_BASE}/auth/refresh`, {
      method: 'POST',
      headers: COOKIE_ENDPOINT_HEADERS,
      auth: false,
    })
    accessToken = response.accessToken
    return response
  } catch {
    accessToken = null
    return null
  }
}

let inFlight: Promise<SignInResponse | null> | null = null

/**
 * Renews the session from the refresh cookie. Returns the new session, or null when
 * there is none (signed out, expired, or offline).
 *
 * Refresh tokens are single-use, so two refreshes must never race:
 * - within this tab, concurrent callers share one request;
 * - across tabs, the Web Locks API makes tabs take turns, so each one sends the newest cookie.
 */
export function refreshSession(): Promise<SignInResponse | null> {
  if (!inFlight) {
    const run =
      typeof navigator !== 'undefined' && navigator.locks
        ? (navigator.locks.request('barabar-session-refresh', requestRefresh) as Promise<SignInResponse | null>)
        : requestRefresh()
    inFlight = run.finally(() => {
      inFlight = null
    })
  }
  return inFlight
}

/** Ends the session on the server and forgets the token here, even if the request fails. */
export async function endSession(): Promise<void> {
  accessToken = null
  try {
    await http<void>(`${API_BASE}/auth/logout`, { method: 'POST', headers: COOKIE_ENDPOINT_HEADERS, auth: false })
  } catch {
    // Signed out locally regardless; the server session will expire on its own.
  }
}
