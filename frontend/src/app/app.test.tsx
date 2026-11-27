import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { getAccessToken, setAccessToken } from '../features/auth/session'
import { asha, fakeServer, jsonResponse, problem, renderApp, session } from '../test/fakeServer'
import { navItems } from './navigation'

afterEach(() => {
  vi.unstubAllGlobals()
  setAccessToken(null)
  window.location.hash = ''
})

const signedIn = { 'POST /api/v1/auth/refresh': () => jsonResponse(200, session()) }

describe('signed-out visitors', () => {
  it('are sent from a protected page to log in, and no protected content is shown', async () => {
    fakeServer()
    const router = renderApp('/overview')

    expect(await screen.findByRole('heading', { level: 1, name: 'Welcome back.' })).toBeTruthy()
    expect(router.state.location.pathname).toBe('/login')
    expect(screen.queryByRole('navigation', { name: 'Main' })).toBeNull()
  })

  it('see Not Found for an unknown address', async () => {
    fakeServer()
    renderApp('/no/such/page')
    expect(await screen.findByRole('heading', { level: 1, name: "This page isn't here." })).toBeTruthy()
  })
})

describe('restoring a session', () => {
  it('uses the refresh cookie on start and shows the signed-in shell', async () => {
    const server = fakeServer(signedIn)
    renderApp('/')

    expect(await screen.findByRole('heading', { level: 1, name: 'Hello, Asha.' })).toBeTruthy()
    const refresh = server.calls('POST /api/v1/auth/refresh')[0]
    expect(refresh.headers['X-Requested-With']).toBe('XMLHttpRequest')
    expect(refresh.headers.Authorization).toBeUndefined()
    expect(getAccessToken()).toBe('access-1')
  })

  it('never writes the access token to browser storage', async () => {
    fakeServer(signedIn)
    renderApp('/')
    await screen.findByRole('heading', { level: 1, name: 'Hello, Asha.' })

    expect(JSON.stringify({ ...localStorage })).not.toContain('access-1')
    expect(JSON.stringify({ ...sessionStorage })).not.toContain('access-1')
    expect(document.cookie).not.toContain('access-1')
  })

  it('sends a signed-in visitor away from the log in page', async () => {
    fakeServer(signedIn)
    const router = renderApp('/login')
    await screen.findByRole('heading', { level: 1, name: 'Hello, Asha.' })
    expect(router.state.location.pathname).toBe('/overview')
  })
})

describe('the signed-in shell', () => {
  it('has both navigations with exactly the links whose pages exist, a skip link and a main landmark', async () => {
    fakeServer(signedIn)
    renderApp('/')
    await screen.findByRole('heading', { level: 1, name: 'Hello, Asha.' })

    const navs = screen.getAllByRole('navigation', { name: 'Main' })
    expect(navs).toHaveLength(2)
    for (const nav of navs) {
      for (const item of navItems) {
        expect(within(nav).getByRole('link', { name: item.label }).getAttribute('href')).toBe(item.to)
      }
    }
    expect(screen.getByRole('link', { name: 'Skip to content' }).getAttribute('href')).toBe('#main')
    expect(screen.getByRole('main').id).toBe('main')
  })

  it('sends "/" to the overview and does not ask a confirmed user to confirm their email', async () => {
    fakeServer(signedIn)
    const router = renderApp('/')
    await screen.findByRole('heading', { level: 1, name: 'Hello, Asha.' })

    expect(router.state.location.pathname).toBe('/overview')
    expect(screen.queryByText('Confirm your email')).toBeNull()
  })

  it('logs out: ends the server session, forgets the token and returns to log in', async () => {
    const server = fakeServer({ ...signedIn, 'POST /api/v1/auth/logout': () => jsonResponse(204) })
    const router = renderApp('/')
    await screen.findByRole('heading', { level: 1, name: 'Hello, Asha.' })

    await userEvent.click(screen.getByRole('button', { name: 'Log out' }))

    expect(await screen.findByRole('heading', { level: 1, name: 'Welcome back.' })).toBeTruthy()
    expect(server.calls('POST /api/v1/auth/logout')[0].headers['X-Requested-With']).toBe('XMLHttpRequest')
    expect(getAccessToken()).toBeNull()
    expect(router.state.location.pathname).toBe('/login')
  })

  it('links to the account from the rail and from the top bar on phones', async () => {
    fakeServer(signedIn)
    const router = renderApp('/')
    await screen.findByRole('heading', { level: 1, name: 'Hello, Asha.' })

    const links = screen.getAllByRole('link', { name: /Your account/ })
    expect(links).toHaveLength(2)
    expect(links.every((link) => link.getAttribute('href') === '/account')).toBe(true)
    await userEvent.click(links[0])
    expect(await screen.findByRole('heading', { level: 1, name: 'Your account' })).toBeTruthy()
    expect(router.state.location.pathname).toBe('/account')
  })

  it('adds an expense from the rail and from the raised button on phones, on any page', async () => {
    const server = fakeServer({ ...signedIn, 'GET /api/v1/circles': () => jsonResponse(200, { items: [] }) })
    renderApp('/account')
    await screen.findByRole('heading', { level: 1, name: 'Your account' })
    // The circles are not fetched until someone asks to add an expense.
    expect(server.calls('GET /api/v1/circles')).toHaveLength(0)

    const buttons = screen.getAllByRole('button', { name: 'Add expense' })
    expect(buttons).toHaveLength(2)
    for (const button of buttons) {
      await userEvent.click(button)
      const dialog = await screen.findByRole('dialog', { name: 'Add expense' })
      // With no circle to put it in, it says so and points to where one is made.
      expect(await within(dialog).findByText(/you are not in one yet/)).toBeTruthy()
      expect(within(dialog).getByRole('link', { name: 'Start a circle first' }).getAttribute('href')).toBe('/circles')
      await userEvent.click(within(dialog).getByRole('button', { name: 'Close' }))
    }
  })
})

describe('the confirm-your-email banner', () => {
  const unverified = { 'POST /api/v1/auth/refresh': () => jsonResponse(200, session({ ...asha, emailVerified: false })) }

  it('is shown to an unconfirmed user without blocking the page, and can resend the email', async () => {
    const server = fakeServer({ ...unverified, 'POST /api/v1/auth/resend-verification': () => jsonResponse(202) })
    renderApp('/')
    await screen.findByRole('heading', { level: 1, name: 'Hello, Asha.' })

    expect(screen.getByText('Confirm your email')).toBeTruthy()
    await userEvent.click(screen.getByRole('button', { name: 'Resend email' }))

    expect(await screen.findByText('Email sent. Check your inbox.')).toBeTruthy()
    expect(server.calls('POST /api/v1/auth/resend-verification')[0].headers.Authorization).toBe('Bearer access-1')
  })

  it('says so when the email could not be sent', async () => {
    fakeServer({
      ...unverified,
      'POST /api/v1/auth/resend-verification': () => problem(429, 'RATE_LIMITED', 'Too many attempts.'),
    })
    renderApp('/')
    await userEvent.click(await screen.findByRole('button', { name: 'Resend email' }))
    expect(await screen.findByText("Couldn't send the email. Try again in a little while.")).toBeTruthy()
  })

  it('can be dismissed', async () => {
    fakeServer(unverified)
    renderApp('/')
    await userEvent.click(await screen.findByRole('button', { name: 'Dismiss' }))
    expect(screen.queryByText('Confirm your email')).toBeNull()
  })
})

describe('an expired access token', () => {
  it('is renewed silently and the request repeated, so the user notices nothing', async () => {
    let refreshes = 0
    const server = fakeServer({
      'POST /api/v1/auth/refresh': () =>
        jsonResponse(200, session({ ...asha, emailVerified: false }, `access-${++refreshes}`)),
      'POST /api/v1/auth/resend-verification': (request) =>
        request.headers.Authorization === 'Bearer access-2'
          ? jsonResponse(202)
          : problem(401, 'UNAUTHENTICATED', 'Please sign in to continue.'),
    })
    renderApp('/')
    await userEvent.click(await screen.findByRole('button', { name: 'Resend email' }))

    expect(await screen.findByText('Email sent. Check your inbox.')).toBeTruthy()
    const attempts = server.calls('POST /api/v1/auth/resend-verification')
    expect(attempts.map((a) => a.headers.Authorization)).toEqual(['Bearer access-1', 'Bearer access-2'])
  })

  it('sends the user to log in when the session cannot be renewed', async () => {
    let refreshes = 0
    fakeServer({
      'POST /api/v1/auth/refresh': () =>
        ++refreshes === 1
          ? jsonResponse(200, session({ ...asha, emailVerified: false }))
          : problem(401, 'REFRESH_INVALID', 'Your session has ended.'),
      'POST /api/v1/auth/resend-verification': () => problem(401, 'UNAUTHENTICATED', 'Please sign in to continue.'),
    })
    const router = renderApp('/')
    await userEvent.click(await screen.findByRole('button', { name: 'Resend email' }))

    expect(await screen.findByRole('heading', { level: 1, name: 'Welcome back.' })).toBeTruthy()
    await waitFor(() => expect(router.state.location.pathname).toBe('/login'))
    expect(getAccessToken()).toBeNull()
  })
})
