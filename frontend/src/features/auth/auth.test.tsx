import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { asha, fakeServer, jsonResponse, problem, renderApp, session } from '../../test/fakeServer'
import { getAccessToken, setAccessToken } from './session'

afterEach(() => {
  vi.unstubAllGlobals()
  setAccessToken(null)
  window.history.replaceState(null, '', '/')
  document.querySelectorAll('script[src*="accounts.google.com"]').forEach((s) => s.remove())
})

const PASSWORD = 'correct horse battery'

function field(label: string) {
  return screen.getByLabelText(label) as HTMLInputElement
}

function errorFor(label: string): string | null | undefined {
  const ids = field(label).getAttribute('aria-describedby')?.split(' ') ?? []
  return field(label).getAttribute('aria-invalid') === 'true' ? document.getElementById(ids[0])?.textContent : null
}

describe('log in', () => {
  it('signs in and lands on the home page', async () => {
    const server = fakeServer({ 'POST /api/v1/auth/login': () => jsonResponse(200, session()) })
    renderApp('/login')

    await userEvent.type(await screen.findByLabelText('Email'), ' asha@example.com ')
    await userEvent.type(field('Password'), PASSWORD)
    await userEvent.click(screen.getByRole('button', { name: 'Log in' }))

    expect(await screen.findByRole('heading', { level: 1, name: 'Hello, Asha.' })).toBeTruthy()
    expect(server.calls('POST /api/v1/auth/login')[0].body).toEqual({ email: 'asha@example.com', password: PASSWORD })
    expect(getAccessToken()).toBe('access-1')
  })

  it('returns the visitor to the page they first asked for', async () => {
    fakeServer({ 'POST /api/v1/auth/login': () => jsonResponse(200, session()) })
    const router = renderApp('/dev/components')
    await screen.findByRole('heading', { level: 1, name: 'Welcome back.' })

    await userEvent.type(field('Email'), 'asha@example.com')
    await userEvent.type(field('Password'), PASSWORD)
    await userEvent.click(screen.getByRole('button', { name: 'Log in' }))

    await waitFor(() => expect(router.state.location.pathname).toBe('/dev/components'))
  })

  it('shows the server message for wrong credentials and keeps the email', async () => {
    fakeServer({
      'POST /api/v1/auth/login': () => problem(401, 'INVALID_CREDENTIALS', "That email and password don't match."),
    })
    renderApp('/login')

    await userEvent.type(await screen.findByLabelText('Email'), 'asha@example.com')
    await userEvent.type(field('Password'), 'wrong password')
    await userEvent.click(screen.getByRole('button', { name: 'Log in' }))

    expect((await screen.findByRole('alert')).textContent).toContain("That email and password don't match.")
    expect(field('Email').value).toBe('asha@example.com')
    expect(getAccessToken()).toBeNull()
  })

  it('explains rate limiting and a lost connection', async () => {
    const server = fakeServer({
      'POST /api/v1/auth/login': () => problem(429, 'RATE_LIMITED', 'Too many attempts. Please wait and try again.'),
    })
    renderApp('/login')
    await userEvent.type(await screen.findByLabelText('Email'), 'asha@example.com')
    await userEvent.type(field('Password'), PASSWORD)
    await userEvent.click(screen.getByRole('button', { name: 'Log in' }))
    expect((await screen.findByRole('alert')).textContent).toContain('Too many attempts.')

    server.on('POST /api/v1/auth/login', () => {
      throw new TypeError('Failed to fetch')
    })
    await userEvent.click(screen.getByRole('button', { name: 'Log in' }))
    await waitFor(() => expect(screen.getByRole('alert').textContent).toContain("Couldn't reach the server."))
  })

  it('validates before sending anything', async () => {
    const server = fakeServer()
    renderApp('/login')
    await userEvent.click(await screen.findByRole('button', { name: 'Log in' }))

    await waitFor(() => expect(errorFor('Email')).toBe('Enter your email address.'))
    expect(errorFor('Password')).toBe('Enter your password.')

    await userEvent.type(field('Email'), 'not-an-email')
    await userEvent.click(screen.getByRole('button', { name: 'Log in' }))
    await waitFor(() => expect(errorFor('Email')).toBe('Enter a valid email address.'))
    expect(server.calls('POST /api/v1/auth/login')).toHaveLength(0)
  })

  it('can show and hide the password', async () => {
    fakeServer()
    renderApp('/login')
    await screen.findByLabelText('Email')
    expect(field('Password').type).toBe('password')

    await userEvent.click(screen.getByRole('button', { name: 'Show password' }))
    expect(field('Password').type).toBe('text')
    await userEvent.click(screen.getByRole('button', { name: 'Hide password' }))
    expect(field('Password').type).toBe('password')
  })
})

describe('Google sign-in button', () => {
  it('is absent, with no divider and no Google script, when the server has no client id', async () => {
    fakeServer()
    renderApp('/login')
    await screen.findByLabelText('Email')
    await waitFor(() => expect(screen.queryByTestId('google-sign-in')).toBeNull())

    expect(screen.queryByText('or')).toBeNull()
    expect(document.querySelector('script[src*="accounts.google.com"]')).toBeNull()
  })

  it('appears and loads the Google script when a client id is configured', async () => {
    fakeServer({ 'GET /api/v1/config': () => jsonResponse(200, { googleClientId: 'client-123.apps.googleusercontent.com' }) })
    renderApp('/register')

    expect(await screen.findByTestId('google-sign-in')).toBeTruthy()
    expect(screen.getByText('or')).toBeTruthy()
    expect(document.querySelector('script[src="https://accounts.google.com/gsi/client"]')).toBeTruthy()
  })
})

describe('register', () => {
  it('creates the account and signs in', async () => {
    const server = fakeServer({
      'POST /api/v1/auth/register': () => jsonResponse(201, session({ ...asha, emailVerified: false })),
    })
    renderApp('/register')

    await userEvent.type(await screen.findByLabelText('Your name'), 'Asha Rao')
    await userEvent.type(field('Email'), 'asha@example.com')
    await userEvent.type(field('Password'), PASSWORD)
    await userEvent.click(screen.getByRole('button', { name: 'Create account' }))

    expect(await screen.findByRole('heading', { level: 1, name: 'Hello, Asha.' })).toBeTruthy()
    expect(screen.getByText('Confirm your email')).toBeTruthy()
    expect(server.calls('POST /api/v1/auth/register')[0].body).toEqual({
      name: 'Asha Rao',
      email: 'asha@example.com',
      password: PASSWORD,
    })
  })

  it('applies the password rules before sending', async () => {
    const server = fakeServer()
    renderApp('/register')
    await userEvent.type(await screen.findByLabelText('Your name'), 'Asha')
    await userEvent.type(field('Email'), 'asha@example.com')
    await userEvent.type(field('Password'), 'too short')
    await userEvent.click(screen.getByRole('button', { name: 'Create account' }))

    await waitFor(() => expect(errorFor('Password')).toBe('Use at least 10 characters.'))
    expect(server.calls('POST /api/v1/auth/register')).toHaveLength(0)
  })

  it('puts server field errors under their fields', async () => {
    fakeServer({
      'POST /api/v1/auth/register': () =>
        problem(400, 'VALIDATION_FAILED', 'One or more fields are invalid.', [
          { field: 'password', message: 'That password is too common. Choose something harder to guess.' },
        ]),
    })
    renderApp('/register')
    await userEvent.type(await screen.findByLabelText('Your name'), 'Asha')
    await userEvent.type(field('Email'), 'asha@example.com')
    await userEvent.type(field('Password'), 'password123')
    await userEvent.click(screen.getByRole('button', { name: 'Create account' }))

    await waitFor(() => expect(errorFor('Password')).toContain('too common'))
    expect(screen.queryByRole('alert')).toBeNull()
  })

  it('says when the email already has an account', async () => {
    fakeServer({
      'POST /api/v1/auth/register': () =>
        problem(409, 'EMAIL_TAKEN', 'An account with this email already exists. Try logging in.'),
    })
    renderApp('/register')
    await userEvent.type(await screen.findByLabelText('Your name'), 'Asha')
    await userEvent.type(field('Email'), 'asha@example.com')
    await userEvent.type(field('Password'), PASSWORD)
    await userEvent.click(screen.getByRole('button', { name: 'Create account' }))

    expect((await screen.findByRole('alert')).textContent).toContain('already exists')
  })
})

describe('forgot password', () => {
  it('confirms in the same words whether or not the account exists', async () => {
    const server = fakeServer({ 'POST /api/v1/auth/forgot-password': () => jsonResponse(202) })
    renderApp('/forgot-password')

    await userEvent.type(await screen.findByLabelText('Email'), 'anyone@example.com')
    await userEvent.click(screen.getByRole('button', { name: 'Send reset link' }))

    expect(await screen.findByRole('heading', { level: 1, name: 'Check your email.' })).toBeTruthy()
    // (The toast area is also a status region, so look through all of them.)
    const statuses = screen.getAllByRole('status').map((s) => s.textContent)
    expect(statuses.some((t) => t?.includes('If anyone@example.com has a Barabar account'))).toBe(true)
    expect(server.calls('POST /api/v1/auth/forgot-password')[0].body).toEqual({ email: 'anyone@example.com' })
  })
})

describe('reset password', () => {
  it('takes the token from the link, hides it from the address bar, and changes the password', async () => {
    const server = fakeServer({ 'POST /api/v1/auth/reset-password': () => jsonResponse(204) })
    window.history.replaceState(null, '', '/reset-password#t=reset-token_123')
    const router = renderApp('/reset-password')

    await userEvent.type(await screen.findByLabelText('New password'), 'a brand new passphrase')
    expect(window.location.hash).toBe('')
    await userEvent.type(field('Repeat new password'), 'a brand new passphrase')
    await userEvent.click(screen.getByRole('button', { name: 'Change password' }))

    expect(await screen.findByText('Password changed. Log in with your new password.')).toBeTruthy()
    expect(router.state.location.pathname).toBe('/login')
    expect(server.calls('POST /api/v1/auth/reset-password')[0].body).toEqual({
      token: 'reset-token_123',
      newPassword: 'a brand new passphrase',
    })
  })

  it('requires the two passwords to match', async () => {
    const server = fakeServer()
    window.history.replaceState(null, '', '/reset-password#t=reset-token_123')
    renderApp('/reset-password')

    await userEvent.type(await screen.findByLabelText('New password'), 'a brand new passphrase')
    await userEvent.type(field('Repeat new password'), 'a different passphrase')
    await userEvent.click(screen.getByRole('button', { name: 'Change password' }))

    await waitFor(() => expect(errorFor('Repeat new password')).toBe("The two passwords don't match."))
    expect(server.calls('POST /api/v1/auth/reset-password')).toHaveLength(0)
  })

  it('explains an expired link and offers a new one', async () => {
    fakeServer({
      'POST /api/v1/auth/reset-password': () => problem(410, 'TOKEN_UNUSABLE', 'This link has expired or was already used.'),
    })
    window.history.replaceState(null, '', '/reset-password#t=old-token')
    renderApp('/reset-password')

    await userEvent.type(await screen.findByLabelText('New password'), 'a brand new passphrase')
    await userEvent.type(field('Repeat new password'), 'a brand new passphrase')
    await userEvent.click(screen.getByRole('button', { name: 'Change password' }))

    expect(await screen.findByRole('heading', { level: 1, name: "This link can't be used." })).toBeTruthy()
    expect(screen.getByRole('link', { name: 'Send a new link' }).getAttribute('href')).toBe('/forgot-password')
  })

  it('shows no form when the link has no token', async () => {
    fakeServer()
    renderApp('/reset-password')
    expect(await screen.findByRole('heading', { level: 1, name: "This link can't be used." })).toBeTruthy()
    expect(screen.queryByLabelText('New password')).toBeNull()
  })
})

describe('verify email', () => {
  it('confirms the address with exactly one request and hides the token', async () => {
    const server = fakeServer({ 'POST /api/v1/auth/verify-email': () => jsonResponse(204) })
    window.history.replaceState(null, '', '/verify-email#t=verify-token_9')
    renderApp('/verify-email')

    expect(await screen.findByRole('heading', { level: 1, name: 'Email confirmed.' })).toBeTruthy()
    expect(window.location.hash).toBe('')
    const calls = server.calls('POST /api/v1/auth/verify-email')
    expect(calls).toHaveLength(1)
    expect(calls[0].body).toEqual({ token: 'verify-token_9' })
    expect(screen.getByRole('link', { name: 'Log in' })).toBeTruthy()
  })

  it('for a signed-in user, refreshes the profile and offers to continue', async () => {
    const server = fakeServer({
      'POST /api/v1/auth/refresh': () => jsonResponse(200, session({ ...asha, emailVerified: false })),
      'POST /api/v1/auth/verify-email': () => jsonResponse(204),
      'GET /api/v1/me': () => jsonResponse(200, asha),
    })
    window.history.replaceState(null, '', '/verify-email#t=verify-token_9')
    renderApp('/verify-email')

    expect(await screen.findByRole('link', { name: 'Continue' })).toBeTruthy()
    await waitFor(() => expect(server.calls('GET /api/v1/me')).toHaveLength(1))
  })

  it('explains a dead link; a signed-in user can send a new one', async () => {
    const server = fakeServer({
      'POST /api/v1/auth/refresh': () => jsonResponse(200, session({ ...asha, emailVerified: false })),
      'POST /api/v1/auth/verify-email': () => problem(410, 'TOKEN_UNUSABLE', 'This link has expired or was already used.'),
      'POST /api/v1/auth/resend-verification': () => jsonResponse(202),
    })
    window.history.replaceState(null, '', '/verify-email#t=old')
    renderApp('/verify-email')

    expect(await screen.findByRole('heading', { level: 1, name: "This link can't be used." })).toBeTruthy()
    await userEvent.click(await screen.findByRole('button', { name: 'Send a new link' }))
    expect(await screen.findByText('We sent a new link. Check your email.')).toBeTruthy()
    expect(server.calls('POST /api/v1/auth/resend-verification')).toHaveLength(1)
  })
})
