import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { asha, emptyPage, fakeServer, jsonResponse, problem, renderApp, session, squareBalances } from '../../test/fakeServer'
import type { Activity } from '../activity/api'
import { describeActivity } from '../activity/wording'
import { getAccessToken, setAccessToken } from '../auth/session'
import type { CircleDetail, Member } from '../circles/api'
import type { DeletionPreview } from './api'

/** The Account page: profile, password, the delete-account dialog, and how a deleted account looks to others. */

afterEach(() => {
  vi.unstubAllGlobals()
  setAccessToken(null)
})

const signedIn = { 'POST /api/v1/auth/refresh': () => jsonResponse(200, session()) }

function field(label: string | RegExp): HTMLInputElement {
  return screen.getByLabelText(label) as HTMLInputElement
}

/** The message tied to a field through aria-describedby: its error, or its hint. */
function describedBy(input: HTMLElement): string {
  return document.getElementById(input.getAttribute('aria-describedby') ?? '')?.textContent ?? ''
}

describe('account page: profile', () => {
  it('shows the profile, saves a change and says so, and updates the name in the shell', async () => {
    const server = fakeServer({
      ...signedIn,
      'PATCH /api/v1/me': (request) =>
        jsonResponse(200, { ...asha, name: 'Asha R. Rao', phone: (request.body as { phone: string }).phone.replaceAll(' ', '') }),
    })
    renderApp('/account')
    await screen.findByRole('heading', { level: 1, name: 'Your account' })

    expect(field('Your name').value).toBe('Asha Rao')
    expect(field('Phone number (optional)').value).toBe('')
    expect(screen.getByText('asha@example.com')).toBeTruthy()
    expect(screen.getByText('Confirmed')).toBeTruthy()
    expect(screen.getByText('With Barabar since 25 Nov 2026.')).toBeTruthy()
    // Nothing to save yet.
    expect((screen.getByRole('button', { name: 'Save profile' }) as HTMLButtonElement).disabled).toBe(true)

    await userEvent.clear(field('Your name'))
    await userEvent.type(field('Your name'), 'Asha R. Rao')
    await userEvent.type(field('Phone number (optional)'), '+91 98765 43210')
    await userEvent.click(screen.getByRole('button', { name: 'Save profile' }))

    const profile = screen.getByRole('region', { name: 'Profile' })
    expect(await within(profile).findByText('Saved')).toBeTruthy()
    expect(within(profile).getByText('Saved').getAttribute('role')).toBe('status')
    expect(server.calls('PATCH /api/v1/me')[0].body).toEqual({ name: 'Asha R. Rao', phone: '+91 98765 43210' })
    // The form now holds what the server stored, and the rail shows the new name.
    expect(field('Phone number (optional)').value).toBe('+919876543210')
    expect(screen.getByRole('link', { name: /Asha R\. Rao/ })).toBeTruthy()
    // Editing again withdraws the "Saved".
    await userEvent.type(field('Your name'), '!')
    expect(within(profile).queryByText('Saved')).toBeNull()
  })

  it('puts a server refusal under the field it is about, and keeps what was typed', async () => {
    fakeServer({
      ...signedIn,
      'PATCH /api/v1/me': () =>
        problem(400, 'VALIDATION_FAILED', 'One or more fields are invalid.', [
          { field: 'phone', message: 'Enter the number with its country code, like +919876543210.' },
        ]),
    })
    renderApp('/account')
    await userEvent.type(await screen.findByLabelText('Phone number (optional)'), '98765')
    await userEvent.click(screen.getByRole('button', { name: 'Save profile' }))

    await waitFor(() => expect(field('Phone number (optional)').getAttribute('aria-invalid')).toBe('true'))
    expect(describedBy(field('Phone number (optional)'))).toBe('Enter the number with its country code, like +919876543210.')
    expect(field('Phone number (optional)').value).toBe('98765')
    expect(screen.queryByText('Saved')).toBeNull()
  })

  it('will not send an empty name', async () => {
    const server = fakeServer(signedIn)
    renderApp('/account')
    await userEvent.clear(await screen.findByLabelText('Your name'))
    await userEvent.click(screen.getByRole('button', { name: 'Save profile' }))

    expect(describedBy(field('Your name'))).toBe('Enter your name.')
    expect(server.calls('PATCH /api/v1/me')).toHaveLength(0)
  })

  it('offers to resend the confirmation email until the address is confirmed', async () => {
    const server = fakeServer({
      'POST /api/v1/auth/refresh': () => jsonResponse(200, session({ ...asha, emailVerified: false })),
      'POST /api/v1/auth/resend-verification': () => jsonResponse(202),
    })
    renderApp('/account')
    const profile = await screen.findByRole('region', { name: 'Profile' })

    expect(within(profile).getByText(/Not confirmed yet/)).toBeTruthy()
    await userEvent.click(within(profile).getByRole('button', { name: 'Resend the email' }))
    expect(await screen.findByText('Email sent. Check your inbox.')).toBeTruthy()
    expect(server.calls('POST /api/v1/auth/resend-verification')).toHaveLength(1)
  })
})

describe('account page: password', () => {
  it('changes the password, clears the form and says other devices were signed out', async () => {
    const server = fakeServer({ ...signedIn, 'POST /api/v1/me/password': () => jsonResponse(204) })
    renderApp('/account')
    await userEvent.type(await screen.findByLabelText('Current password'), 'correct horse battery')
    await userEvent.type(field('New password'), 'a brand new passphrase')
    await userEvent.click(screen.getByRole('button', { name: 'Change password' }))

    expect(await screen.findByText(/Password changed\. Every other device has been signed out/)).toBeTruthy()
    expect(server.calls('POST /api/v1/me/password')[0].body).toEqual({
      currentPassword: 'correct horse battery',
      newPassword: 'a brand new passphrase',
    })
    expect(field('Current password').value).toBe('')
    expect(field('New password').value).toBe('')
    // Still signed in here.
    expect(getAccessToken()).toBe('access-1')
  })

  it('says so under the right field when the current password is wrong or the new one is refused', async () => {
    const server = fakeServer({
      ...signedIn,
      'POST /api/v1/me/password': () => problem(401, 'INVALID_CREDENTIALS', "Your current password isn't right."),
    })
    renderApp('/account')
    await userEvent.type(await screen.findByLabelText('Current password'), 'not my password')
    await userEvent.type(field('New password'), 'a brand new passphrase')
    await userEvent.click(screen.getByRole('button', { name: 'Change password' }))

    await waitFor(() => expect(describedBy(field('Current password'))).toBe("Your current password isn't right."))
    // A wrong password here is not a lost session: the user stays signed in and on the page.
    expect(getAccessToken()).toBe('access-1')
    expect(screen.getByRole('heading', { level: 1, name: 'Your account' })).toBeTruthy()

    server.on('POST /api/v1/me/password', () =>
      problem(400, 'VALIDATION_FAILED', 'One or more fields are invalid.', [
        { field: 'newPassword', message: 'That password is too common. Choose something harder to guess.' },
      ]),
    )
    await userEvent.click(screen.getByRole('button', { name: 'Change password' }))
    await waitFor(() =>
      expect(describedBy(field('New password'))).toBe('That password is too common. Choose something harder to guess.'),
    )
  })

  it('checks both fields before sending anything', async () => {
    const server = fakeServer(signedIn)
    renderApp('/account')
    await userEvent.type(await screen.findByLabelText('New password'), 'short')
    await userEvent.click(screen.getByRole('button', { name: 'Change password' }))

    expect(describedBy(field('Current password'))).toBe('Enter your current password.')
    expect(describedBy(field('New password'))).toBe('Use at least 10 characters.')
    expect(server.calls('POST /api/v1/me/password')).toHaveLength(0)
  })

  it('lets an account that signs in with Google set a first password, without asking for a current one', async () => {
    const googleOnly = { ...asha, hasPassword: false, googleLinked: true }
    const server = fakeServer({
      'POST /api/v1/auth/refresh': () => jsonResponse(200, session(googleOnly)),
      'GET /api/v1/config': () => jsonResponse(200, { googleClientId: 'client-123' }),
      'POST /api/v1/me/password': () => jsonResponse(204),
      'GET /api/v1/me': () => jsonResponse(200, { ...googleOnly, hasPassword: true }),
    })
    renderApp('/account')
    const security = await screen.findByRole('region', { name: 'Security' })

    expect(within(security).getByRole('heading', { name: 'Set a password' })).toBeTruthy()
    expect(within(security).queryByLabelText('Current password')).toBeNull()
    expect(await within(security).findByText(/^Linked\./)).toBeTruthy()

    await userEvent.type(field('New password'), 'a brand new passphrase')
    await userEvent.click(within(security).getByRole('button', { name: 'Set password' }))

    expect(await screen.findByText(/Password set\./)).toBeTruthy()
    expect(server.calls('POST /api/v1/me/password')[0].body).toEqual({ newPassword: 'a brand new passphrase' })
    // The form now asks for the current password, as for any account that has one.
    expect(await within(security).findByLabelText('Current password')).toBeTruthy()
  })

  it('says nothing about Google when this server does not offer it', async () => {
    fakeServer(signedIn)
    renderApp('/account')
    const security = await screen.findByRole('region', { name: 'Security' })
    expect(within(security).queryByText('Google sign-in')).toBeNull()
  })

  it('logs out from the page', async () => {
    const server = fakeServer({ ...signedIn, 'POST /api/v1/auth/logout': () => jsonResponse(204) })
    const router = renderApp('/account')
    const security = await screen.findByRole('region', { name: 'Security' })
    await userEvent.click(within(security).getByRole('button', { name: 'Log out' }))

    expect(await screen.findByRole('heading', { level: 1, name: 'Welcome back.' })).toBeTruthy()
    expect(server.calls('POST /api/v1/auth/logout')).toHaveLength(1)
    expect(router.state.location.pathname).toBe('/login')
  })
})

describe('account page: the rest', () => {
  it('links to the legal pages', async () => {
    fakeServer(signedIn)
    renderApp('/account')
    const legal = await screen.findByRole('region', { name: 'Legal' })
    expect(within(legal).getByRole('link', { name: 'Privacy policy' }).getAttribute('href')).toBe('/privacy')
    expect(within(legal).getByRole('link', { name: 'Terms of use' }).getAttribute('href')).toBe('/terms')
  })

  it('needs a signed-in user', async () => {
    fakeServer()
    const router = renderApp('/account')
    expect(await screen.findByRole('heading', { level: 1, name: 'Welcome back.' })).toBeTruthy()
    expect(router.state.location.pathname).toBe('/login')
  })
})

describe('deleting the account', () => {
  const preview: DeletionPreview = {
    outstanding: [
      { circleId: 9, circleName: 'Goa 2026', yourNetMinor: 1408500 },
      { circleId: 5, circleName: 'Flat 4B', yourNetMinor: -31500 },
    ],
    circlesToBeDeleted: [{ id: 12, name: 'Just me' }],
    adminTransfers: [{ circleId: 9, circleName: 'Goa 2026', newAdminName: 'Meera' }],
  }
  const nothingAffected: DeletionPreview = { outstanding: [], circlesToBeDeleted: [], adminTransfers: [] }

  async function open() {
    await userEvent.click(await screen.findByRole('button', { name: 'Delete account' }))
    return screen.findByRole('dialog', { name: 'Delete your account?' })
  }

  it('shows what will be affected, and only deletes once DELETE and the password are given', async () => {
    const server = fakeServer({
      ...signedIn,
      'GET /api/v1/me/deletion-preview': () => jsonResponse(200, preview),
      'DELETE /api/v1/me': () => jsonResponse(204),
    })
    const router = renderApp('/account')
    const dialog = await open()

    expect(await within(dialog).findByText('Goa 2026: you are owed ₹14,085.00')).toBeTruthy()
    expect(within(dialog).getByText('Flat 4B: you owe ₹315.00')).toBeTruthy()
    expect(within(dialog).getByRole('heading', { name: 'This circle will be deleted' })).toBeTruthy()
    expect(within(dialog).getByText('Just me')).toBeTruthy()
    expect(within(dialog).getByText('Goa 2026: Meera')).toBeTruthy()
    expect(within(dialog).getByText(/stay in your circles under the name "Deleted user"/)).toBeTruthy()

    const confirm = within(dialog).getByRole('button', { name: 'Delete account' }) as HTMLButtonElement
    // The dangerous button is never where focus starts.
    expect(document.activeElement).not.toBe(confirm)
    expect(confirm.disabled).toBe(true)
    await userEvent.type(within(dialog).getByLabelText('Type DELETE to confirm'), 'delete')
    await userEvent.type(within(dialog).getByLabelText('Your password'), 'correct horse battery')
    expect(confirm.disabled).toBe(true)
    await userEvent.clear(within(dialog).getByLabelText('Type DELETE to confirm'))
    await userEvent.type(within(dialog).getByLabelText('Type DELETE to confirm'), 'DELETE')
    expect(confirm.disabled).toBe(false)
    expect(server.calls('DELETE /api/v1/me')).toHaveLength(0)

    await userEvent.click(confirm)

    expect(await screen.findByRole('heading', { level: 1, name: 'Your account is deleted.' })).toBeTruthy()
    expect(server.calls('DELETE /api/v1/me')[0].body).toEqual({ confirm: 'DELETE', password: 'correct horse battery' })
    expect(router.state.location.pathname).toBe('/goodbye')
    // Signed out here, with nothing of the old session left, and no call to log out: the server already ended it.
    await waitFor(() => expect(getAccessToken()).toBeNull())
    expect(screen.queryByRole('navigation', { name: 'Main' })).toBeNull()
    expect(server.calls('POST /api/v1/auth/logout')).toHaveLength(0)
    expect(screen.getByRole('link', { name: 'Go to the start page' }).getAttribute('href')).toBe('/')
  })

  it('keeps the dialog open and names the problem when the password is wrong', async () => {
    fakeServer({
      ...signedIn,
      'GET /api/v1/me/deletion-preview': () => jsonResponse(200, nothingAffected),
      'DELETE /api/v1/me': () => problem(401, 'INVALID_CREDENTIALS', "That password isn't right."),
    })
    const router = renderApp('/account')
    const dialog = await open()
    await userEvent.type(await within(dialog).findByLabelText('Type DELETE to confirm'), 'DELETE')
    await userEvent.type(within(dialog).getByLabelText('Your password'), 'not my password')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Delete account' }))

    await waitFor(() => expect(describedBy(within(dialog).getByLabelText('Your password'))).toBe("That password isn't right."))
    expect(router.state.location.pathname).toBe('/account')
    expect(getAccessToken()).toBe('access-1')
    // With nothing affected, no list of consequences is shown.
    expect(within(dialog).queryByText(/will be deleted/)).toBeNull()
    expect(within(dialog).queryByText(/You are not settled up/)).toBeNull()
  })

  it('asks an account without a password only for the word', async () => {
    const server = fakeServer({
      'POST /api/v1/auth/refresh': () => jsonResponse(200, session({ ...asha, hasPassword: false, googleLinked: true })),
      'GET /api/v1/me/deletion-preview': () => jsonResponse(200, nothingAffected),
      'DELETE /api/v1/me': () => jsonResponse(204),
    })
    renderApp('/account')
    const dialog = await open()
    await userEvent.type(await within(dialog).findByLabelText('Type DELETE to confirm'), 'DELETE')
    expect(within(dialog).queryByLabelText('Your password')).toBeNull()
    await userEvent.click(within(dialog).getByRole('button', { name: 'Delete account' }))

    expect(await screen.findByRole('heading', { level: 1, name: 'Your account is deleted.' })).toBeTruthy()
    expect(server.calls('DELETE /api/v1/me')[0].body).toEqual({ confirm: 'DELETE' })
  })

  it('will not delete when it could not find out what would be affected', async () => {
    const server = fakeServer({
      ...signedIn,
      'GET /api/v1/me/deletion-preview': () => problem(500, 'INTERNAL_ERROR', 'Something went wrong on our side.'),
    })
    renderApp('/account')
    const dialog = await open()

    expect((await within(dialog).findByRole('alert')).textContent).toContain("can't be deleted right now")
    expect(within(dialog).queryByLabelText('Type DELETE to confirm')).toBeNull()
    expect((within(dialog).getByRole('button', { name: 'Delete account' }) as HTMLButtonElement).disabled).toBe(true)

    server.on('GET /api/v1/me/deletion-preview', () => jsonResponse(200, nothingAffected))
    await userEvent.click(within(dialog).getByRole('button', { name: 'Try again' }))
    expect(await within(dialog).findByLabelText('Type DELETE to confirm')).toBeTruthy()
  })

  it('can be backed out of, leaving the account as it was', async () => {
    const server = fakeServer({ ...signedIn, 'GET /api/v1/me/deletion-preview': () => jsonResponse(200, nothingAffected) })
    renderApp('/account')
    const dialog = await open()
    await userEvent.click(within(dialog).getByRole('button', { name: 'Keep my account' }))

    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
    expect(server.calls('DELETE /api/v1/me')).toHaveLength(0)
    expect(screen.getByRole('heading', { level: 1, name: 'Your account' })).toBeTruthy()
  })

  it('does not show the goodbye page to someone who just types its address', async () => {
    fakeServer()
    const router = renderApp('/goodbye')
    expect(await screen.findByRole('heading', { level: 1, name: 'Shared costs, kept even.' })).toBeTruthy()
    expect(router.state.location.pathname).toBe('/')
  })
})

describe('a member whose account was deleted', () => {
  function member(overrides: Partial<Member>): Member {
    return {
      id: 1,
      displayName: 'Asha Rao',
      role: 'MEMBER',
      status: 'ACTIVE',
      hasAccount: true,
      accountDeleted: false,
      isYou: false,
      invitePending: false,
      joinedAt: '2026-11-25T10:00:00Z',
      ...overrides,
    }
  }
  const gone = member({ id: 31, displayName: 'Deleted user', hasAccount: false, accountDeleted: true })
  const circle: CircleDetail = {
    id: 5,
    name: 'Goa 2026',
    description: null,
    icon: 'sun',
    currency: 'INR',
    simplifyDebts: true,
    memberCount: 2,
    members: [member({ id: 30, role: 'ADMIN', isYou: true }), gone],
    yourNetMinor: 0,
    yourRole: 'ADMIN',
    yourMemberId: 30,
    version: 0,
  }
  const page = {
    ...signedIn,
    'GET /api/v1/circles/5': () => jsonResponse(200, circle),
    'GET /api/v1/circles/5/expenses': emptyPage,
    'GET /api/v1/circles/5/balances': squareBalances,
    'GET /api/v1/circles/5/settlements': emptyPage,
    'GET /api/v1/circles/5/recurring': () => jsonResponse(200, { items: [] }),
  }

  it('is labelled as such, and an admin is offered removal but neither an invite link nor the admin role', async () => {
    fakeServer(page)
    renderApp('/circles/5')
    const row = await screen.findByRole('button', { name: /^Manage Deleted user/ })

    expect(row.textContent).toContain('Account deleted')
    expect(row.textContent).not.toContain('Not joined yet')
    await userEvent.click(row)
    const dialog = screen.getByRole('dialog', { name: 'Deleted user' })
    expect(within(dialog).getByText('Deleted their account')).toBeTruthy()
    expect(within(dialog).getByText(/Once they are settled up, an admin can remove them/)).toBeTruthy()
    expect(within(dialog).queryByRole('button', { name: /invite link/i })).toBeNull()
    expect(within(dialog).queryByRole('button', { name: 'Make admin' })).toBeNull()
    expect(within(dialog).getByRole('button', { name: 'Remove from circle' })).toBeTruthy()
  })

  it('cannot be opened by a plain member, who has nothing they could do', async () => {
    fakeServer({
      ...page,
      'GET /api/v1/circles/5': () =>
        jsonResponse(200, { ...circle, yourRole: 'MEMBER', members: [member({ id: 30, isYou: true }), gone] }),
    })
    renderApp('/circles/5')
    expect(await screen.findByText('Account deleted')).toBeTruthy()
    expect(screen.queryByRole('button', { name: /^Manage Deleted user/ })).toBeNull()
  })

  it('is described in the timeline without a name', () => {
    const entry: Activity = {
      id: 1,
      circleId: 5,
      circleName: 'Goa 2026',
      type: 'ACCOUNT_DELETED',
      actor: null,
      entityType: 'MEMBER',
      entityId: 31,
      details: { settled: true },
      canRestore: false,
      createdAt: '2026-11-26T10:00:00Z',
    }
    expect(describeActivity(entry, false)).toBe('Someone deleted their Barabar account and left the circle')
    expect(describeActivity(entry, true)).toBe('Someone deleted their Barabar account and left Goa 2026')
    expect(describeActivity({ ...entry, details: { settled: false } }, true)).toBe(
      'Someone deleted their Barabar account, in Goa 2026. They stay as "Deleted user" until they are settled up',
    )
  })
})
