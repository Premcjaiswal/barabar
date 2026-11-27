/**
 * The one HTTP client for the app. It sends and reads JSON, and turns every failure
 * (an API problem response, a non-JSON error page, or no network) into an {@link ApiError}
 * so screens handle errors in a single way.
 */

export const API_BASE = '/api/v1'

export interface FieldError {
  field: string
  message: string
}

export class ApiError extends Error {
  readonly status: number
  readonly code: string
  readonly fieldErrors: FieldError[]
  readonly requestId: string | undefined

  constructor(status: number, code: string, message: string, fieldErrors: FieldError[] = [], requestId?: string) {
    super(message)
    this.name = 'ApiError'
    this.status = status
    this.code = code
    this.fieldErrors = fieldErrors
    this.requestId = requestId
  }

  /** True when the request never reached the server. */
  get isNetworkError(): boolean {
    return this.code === 'NETWORK_ERROR'
  }

  fieldMessage(field: string): string | undefined {
    return this.fieldErrors.find((e) => e.field === field)?.message
  }
}

interface ProblemBody {
  code?: unknown
  detail?: unknown
  title?: unknown
  fieldErrors?: unknown
  requestId?: unknown
}

function toFieldErrors(value: unknown): FieldError[] {
  if (!Array.isArray(value)) return []
  return value.filter(
    (e): e is FieldError =>
      typeof e === 'object' && e !== null && typeof e.field === 'string' && typeof e.message === 'string',
  )
}

async function toApiError(response: Response): Promise<ApiError> {
  let body: ProblemBody = {}
  try {
    body = (await response.json()) as ProblemBody
  } catch {
    // Not JSON (for example a proxy error page). Fall through to the generic message.
  }
  const code = typeof body.code === 'string' ? body.code : 'UNEXPECTED_RESPONSE'
  const message =
    typeof body.detail === 'string'
      ? body.detail
      : typeof body.title === 'string'
        ? body.title
        : 'Something went wrong. Please try again.'
  const requestId = typeof body.requestId === 'string' ? body.requestId : undefined
  return new ApiError(response.status, code, message, toFieldErrors(body.fieldErrors), requestId)
}

export interface RequestOptions {
  method?: 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE'
  body?: unknown
  headers?: Record<string, string>
  signal?: AbortSignal
  /**
   * Set to false for calls that must never trigger a silent session refresh
   * (the auth endpoints themselves). Default true.
   */
  auth?: boolean
  /** 'text' returns the response body as it is, for downloads. Default 'json'. */
  as?: 'json' | 'text'
}

/**
 * How the client gets and renews the access token. The auth module registers this once;
 * keeping it as a hook means this file knows nothing about how sessions work.
 */
export interface SessionHooks {
  /** The current access token, or null when signed out. It lives in memory only. */
  getAccessToken: () => string | null
  /** Tries to renew the session. Resolves true when a new access token is available. */
  refresh: () => Promise<boolean>
  /** Called when the session could not be renewed: the user must sign in again. */
  onSessionLost: () => void
}

let session: SessionHooks | null = null

export function registerSession(hooks: SessionHooks | null): void {
  session = hooks
}

/** Requests an absolute path on our own origin. Most callers want {@link api} instead. */
export async function http<T>(url: string, options: RequestOptions = {}): Promise<T> {
  const useSession = options.auth !== false && session !== null && url.startsWith(API_BASE)
  try {
    return await send<T>(url, options, useSession)
  } catch (error) {
    // An expired access token: renew the session once and repeat the request.
    if (useSession && error instanceof ApiError && error.code === 'UNAUTHENTICATED' && session) {
      if (await session.refresh()) {
        return send<T>(url, options, true)
      }
      session.onSessionLost()
    }
    throw error
  }
}

async function send<T>(url: string, options: RequestOptions, withToken: boolean): Promise<T> {
  const headers: Record<string, string> = { Accept: options.as === 'text' ? '*/*' : 'application/json', ...options.headers }
  const token = withToken ? session?.getAccessToken() : null
  if (token) headers.Authorization = `Bearer ${token}`
  let body: string | undefined
  if (options.body !== undefined) {
    headers['Content-Type'] = 'application/json'
    body = JSON.stringify(options.body)
  }

  let response: Response
  try {
    response = await fetch(url, {
      method: options.method ?? 'GET',
      headers,
      body,
      signal: options.signal,
      credentials: 'same-origin',
    })
  } catch (cause) {
    // A cancelled request is not an error to show; let it pass through for the caller to ignore.
    // (Checked by name: an AbortError is a DOMException, which is not always an Error subclass.)
    if (typeof cause === 'object' && cause !== null && 'name' in cause && cause.name === 'AbortError') throw cause
    throw new ApiError(0, 'NETWORK_ERROR', "Couldn't reach the server. Check your connection and try again.")
  }

  if (!response.ok) throw await toApiError(response)
  // Several endpoints answer with no body at all (204, and 202 for "accepted").
  const text = await response.text()
  if (options.as === 'text') return text as T
  return (text === '' ? undefined : JSON.parse(text)) as T
}

/** Versioned API calls: `api.get('/circles')` requests `/api/v1/circles`. */
export const api = {
  get: <T>(path: string, signal?: AbortSignal) => http<T>(API_BASE + path, { signal }),
  /** A text download, such as a CSV file. */
  getText: (path: string) => http<string>(API_BASE + path, { as: 'text' }),
  post: <T>(path: string, body?: unknown, headers?: Record<string, string>, extra?: Pick<RequestOptions, 'auth'>) =>
    http<T>(API_BASE + path, { method: 'POST', body, headers, ...extra }),
  put: <T>(path: string, body?: unknown) => http<T>(API_BASE + path, { method: 'PUT', body }),
  patch: <T>(path: string, body?: unknown) => http<T>(API_BASE + path, { method: 'PATCH', body }),
  delete: <T>(path: string, body?: unknown) => http<T>(API_BASE + path, { method: 'DELETE', body }),
}
