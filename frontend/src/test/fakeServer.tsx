import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render } from '@testing-library/react'
import { createMemoryRouter, RouterProvider } from 'react-router-dom'
import { vi } from 'vitest'
import { routes } from '../app/routes'
import type { SignInResponse, User } from '../features/auth/session'

export interface FakeRequest {
  method: string
  /** The path without its query string. */
  path: string
  /** The query string parameters. */
  query: Record<string, string>
  body: unknown
  headers: Record<string, string>
}

type Handler = (request: FakeRequest) => Response

export function jsonResponse(status: number, body?: unknown): Response {
  return new Response(body === undefined ? null : JSON.stringify(body), {
    status,
    headers: body === undefined ? {} : { 'Content-Type': 'application/json' },
  })
}

export function problem(status: number, code: string, detail: string, fieldErrors?: Array<{ field: string; message: string }>) {
  return jsonResponse(status, { type: 'about:blank', title: code, status, code, detail, fieldErrors, requestId: 'test' })
}

export const asha: User = {
  id: 7,
  name: 'Asha Rao',
  email: 'asha@example.com',
  emailVerified: true,
  phone: null,
  hasPassword: true,
  googleLinked: false,
  createdAt: '2026-11-25T10:00:00Z',
}

export function session(user: User = asha, accessToken = 'access-1'): SignInResponse {
  return { accessToken, expiresIn: 900, user }
}

/**
 * Replaces fetch with a tiny in-memory server. Routes are keyed "METHOD /path" (no query string).
 * Unlisted routes answer 404, and every request is recorded for assertions.
 * By default there is no session (refresh answers 401), Google sign-in is off and the overview is empty.
 */
export function fakeServer(routesByKey: Record<string, Handler> = {}) {
  const handlers: Record<string, Handler> = {
    'POST /api/v1/auth/refresh': () => problem(401, 'REFRESH_INVALID', 'Your session has ended.'),
    'GET /api/v1/config': () => jsonResponse(200, { googleClientId: null }),
    // Signing in lands on the overview; tests about something else get an empty one.
    'GET /api/v1/overview': () =>
      jsonResponse(200, { owedToYouMinor: 0, youOweMinor: 0, yourShareThisMonthMinor: 0, month: '2026-11', circles: [], recentExpenses: [] }),
    ...routesByKey,
  }
  const requests: FakeRequest[] = []

  vi.stubGlobal(
    'fetch',
    vi.fn(async (url: string, init: RequestInit = {}) => {
      const [path, search = ''] = url.split('?')
      const request: FakeRequest = {
        method: init.method ?? 'GET',
        path,
        query: Object.fromEntries(new URLSearchParams(search)),
        body: typeof init.body === 'string' ? JSON.parse(init.body) : undefined,
        headers: (init.headers ?? {}) as Record<string, string>,
      }
      requests.push(request)
      const handler = handlers[`${request.method} ${request.path}`]
      return handler ? handler(request) : problem(404, 'NOT_FOUND', 'Not found.')
    }),
  )

  return {
    requests,
    /** Requests made to one route, oldest first. */
    calls: (key: string) => requests.filter((r) => `${r.method} ${r.path}` === key),
    /** Adds or replaces a route while the test runs. */
    on: (key: string, handler: Handler) => {
      handlers[key] = handler
    },
  }
}

/** Renders the whole app at an address, exactly as main.tsx does but with an in-memory router. */
export function renderApp(path: string) {
  const router = createMemoryRouter(routes, { initialEntries: [path] })
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  render(
    <QueryClientProvider client={queryClient}>
      <RouterProvider router={router} />
    </QueryClientProvider>,
  )
  return router
}

/** An empty page in the shape the API uses for paged lists. */
export function emptyPage() {
  return jsonResponse(200, { items: [], page: 0, size: 20, totalItems: 0, totalPages: 0 })
}

/** One page holding all the given items. */
export function pageOf<T>(items: T[]) {
  return jsonResponse(200, { items, page: 0, size: 20, totalItems: items.length, totalPages: items.length === 0 ? 0 : 1 })
}

/** Balances for a circle where nobody owes anything, for tests that are about something else. */
export function squareBalances() {
  return jsonResponse(200, { currency: 'INR', simplifyDebts: true, mode: 'SIMPLIFIED', members: [], debts: [], yourNetMinor: 0 })
}
