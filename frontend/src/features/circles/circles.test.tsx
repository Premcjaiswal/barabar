import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { emptyPage, fakeServer, jsonResponse, problem, renderApp, session, squareBalances } from '../../test/fakeServer'
import { setAccessToken } from '../auth/session'
import type { CircleDetail, CircleSummary, Member } from './api'

afterEach(() => {
  vi.unstubAllGlobals()
  setAccessToken(null)
  window.history.replaceState(null, '', '/')
})

const signedIn = {
  'POST /api/v1/auth/refresh': () => jsonResponse(200, session()),
  // The circle page also loads its expenses and balances; these tests are about people, so there are none.
  'GET /api/v1/circles/5/expenses': emptyPage,
  'GET /api/v1/circles/9/expenses': emptyPage,
  'GET /api/v1/circles/5/balances': squareBalances,
  'GET /api/v1/circles/9/balances': squareBalances,
  'GET /api/v1/circles/5/settlements': emptyPage,
  'GET /api/v1/circles/9/settlements': emptyPage,
}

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

const you = member({ id: 30, displayName: 'Asha Rao', role: 'ADMIN', isYou: true })
const rohit = member({ id: 31, displayName: 'Rohit', hasAccount: false, invitePending: true })
const meera = member({ id: 32, displayName: 'Meera' })

function detail(overrides: Partial<CircleDetail> = {}): CircleDetail {
  return {
    id: 5,
    name: 'Goa 2026',
    description: 'Four days by the sea',
    icon: 'sun',
    currency: 'INR',
    simplifyDebts: true,
    memberCount: 3,
    members: [you, rohit, meera],
    yourNetMinor: 0,
    yourRole: 'ADMIN',
    yourMemberId: 30,
    version: 2,
    ...overrides,
  }
}

function summary(id: number, name: string, memberCount: number): CircleSummary {
  return {
    id,
    name,
    description: null,
    icon: 'home',
    currency: 'INR',
    simplifyDebts: true,
    memberCount,
    members: [],
    yourNetMinor: 0,
    yourRole: 'ADMIN',
    version: 0,
  }
}

const invitation = { inviteUrl: 'http://localhost:5173/join#t=fresh-token', expiresAt: '2026-12-02T10:00:00Z' }

describe('circles list', () => {
  it('guides a new user to start their first circle', async () => {
    fakeServer({ ...signedIn, 'GET /api/v1/circles': () => jsonResponse(200, { items: [] }) })
    renderApp('/circles')

    expect(await screen.findByRole('heading', { name: 'No circles yet' })).toBeTruthy()
    expect(screen.getByRole('button', { name: 'Start your first circle' })).toBeTruthy()
  })

  it('lists circles with their size and links to each', async () => {
    fakeServer({
      ...signedIn,
      'GET /api/v1/circles': () => jsonResponse(200, { items: [summary(5, 'Goa 2026', 4), summary(6, 'Solo', 1)] }),
    })
    renderApp('/circles')

    const goa = await screen.findByRole('link', { name: /Goa 2026/ })
    expect(goa.getAttribute('href')).toBe('/circles/5')
    expect(goa.textContent).toContain('4 people')
    expect(screen.getByRole('link', { name: /Solo/ }).textContent).toContain('Just you')
  })

  it('shows an error with a retry when the list cannot be loaded', async () => {
    const server = fakeServer({ ...signedIn, 'GET /api/v1/circles': () => problem(500, 'INTERNAL_ERROR', 'Something went wrong on our side.') })
    renderApp('/circles')

    expect((await screen.findByRole('alert')).textContent).toContain("We couldn't load your circles.")
    server.on('GET /api/v1/circles', () => jsonResponse(200, { items: [summary(5, 'Goa 2026', 2)] }))
    await userEvent.click(screen.getByRole('button', { name: 'Try again' }))
    expect(await screen.findByRole('link', { name: /Goa 2026/ })).toBeTruthy()
  })

  it('creates a circle and opens it', async () => {
    const server = fakeServer({
      ...signedIn,
      'GET /api/v1/circles': () => jsonResponse(200, { items: [] }),
      'POST /api/v1/circles': () => jsonResponse(201, summary(9, 'Flat 4B', 1)),
      'GET /api/v1/circles/9': () => jsonResponse(200, detail({ id: 9, name: 'Flat 4B', members: [you], memberCount: 1 })),
    })
    const router = renderApp('/circles')

    await userEvent.click(await screen.findByRole('button', { name: 'New circle' }))
    const dialog = screen.getByRole('dialog', { name: 'New circle' })
    await userEvent.type(within(dialog).getByLabelText('Name'), 'Flat 4B')
    await userEvent.click(within(dialog).getByRole('radio', { name: 'Home' }))
    await userEvent.click(within(dialog).getByRole('button', { name: 'Create circle' }))

    expect(await screen.findByRole('heading', { level: 1, name: 'Flat 4B' })).toBeTruthy()
    expect(router.state.location.pathname).toBe('/circles/9')
    expect(server.calls('POST /api/v1/circles')[0].body).toEqual({ name: 'Flat 4B', icon: 'home' })
  })

  it('will not create a circle without a name', async () => {
    const server = fakeServer({ ...signedIn, 'GET /api/v1/circles': () => jsonResponse(200, { items: [] }) })
    renderApp('/circles')
    await userEvent.click(await screen.findByRole('button', { name: 'New circle' }))
    await userEvent.click(screen.getByRole('button', { name: 'Create circle' }))

    expect(await screen.findByText('Give the circle a name.')).toBeTruthy()
    expect(server.calls('POST /api/v1/circles')).toHaveLength(0)
  })

  it('takes a pasted invite link to the join page, and rejects text that is not one', async () => {
    fakeServer({
      ...signedIn,
      'GET /api/v1/circles': () => jsonResponse(200, { items: [] }),
      'POST /api/v1/invitations/preview': () =>
        jsonResponse(200, { circleName: 'Goa 2026', invitedName: 'Rohit', invitedBy: 'Asha Rao', memberCount: 2 }),
    })
    const router = renderApp('/circles')
    await userEvent.click(await screen.findByRole('button', { name: 'Join a circle' }))

    await userEvent.type(screen.getByLabelText('Invite link'), 'hello there')
    await userEvent.click(screen.getByRole('button', { name: 'Continue' }))
    expect(await screen.findByText(/doesn't look like a Barabar invite link/)).toBeTruthy()

    await userEvent.clear(screen.getByLabelText('Invite link'))
    await userEvent.type(screen.getByLabelText('Invite link'), 'https://barabar.example/join#t=abc_123')
    await userEvent.click(screen.getByRole('button', { name: 'Continue' }))
    expect(await screen.findByRole('heading', { level: 1, name: 'Join Goa 2026?' })).toBeTruthy()
    expect(router.state.location.pathname).toBe('/join')
  })
})

describe('circle page', () => {
  it('shows the circle and its people, marking you, admins and those who have not joined', async () => {
    fakeServer({ ...signedIn, 'GET /api/v1/circles/5': () => jsonResponse(200, detail()) })
    renderApp('/circles/5')

    expect(await screen.findByRole('heading', { level: 1, name: 'Goa 2026' })).toBeTruthy()
    expect(screen.getByText('Four days by the sea')).toBeTruthy()
    expect(screen.getByRole('heading', { name: '3 people' })).toBeTruthy()

    const rows = within(screen.getByRole('list')).getAllByRole('listitem')
    expect(rows).toHaveLength(3)
    expect(rows[0].textContent).toContain('Asha Rao')
    expect(rows[0].textContent).toContain('You')
    expect(rows[0].textContent).toContain('Admin')
    expect(rows[1].textContent).toContain('Not joined yet · invite link sent')
    expect(screen.getByRole('link', { name: 'Circle settings' }).getAttribute('href')).toBe('/circles/5/settings')
  })

  it('hides people who have left', async () => {
    fakeServer({
      ...signedIn,
      'GET /api/v1/circles/5': () =>
        jsonResponse(200, detail({ members: [you, member({ id: 40, displayName: 'Gone Person', status: 'LEFT' })], memberCount: 1 })),
    })
    renderApp('/circles/5')
    expect(await screen.findByRole('heading', { name: "It's just you so far" })).toBeTruthy()
    expect(screen.queryByText('Gone Person')).toBeNull()
  })

  it('gives a plain member no admin controls', async () => {
    fakeServer({
      ...signedIn,
      'GET /api/v1/circles/5': () =>
        jsonResponse(200, detail({ yourRole: 'MEMBER', members: [member({ ...you, role: 'MEMBER' }), rohit, member({ ...meera, role: 'ADMIN' })] })),
    })
    renderApp('/circles/5')
    await screen.findByRole('heading', { level: 1, name: 'Goa 2026' })

    expect(screen.queryByRole('link', { name: 'Circle settings' })).toBeNull()
    // They can manage themself and invite the person who has not joined, but not other members.
    expect(screen.getByRole('button', { name: /^Manage Asha Rao/ })).toBeTruthy()
    expect(screen.getByRole('button', { name: /^Manage Rohit/ })).toBeTruthy()
    expect(screen.queryByRole('button', { name: /^Manage Meera/ })).toBeNull()

    await userEvent.click(screen.getByRole('button', { name: /^Manage Rohit/ }))
    const dialog = screen.getByRole('dialog', { name: 'Rohit' })
    expect(within(dialog).getByRole('button', { name: 'Make a new link' })).toBeTruthy()
    expect(within(dialog).queryByRole('button', { name: 'Remove from circle' })).toBeNull()
    expect(within(dialog).queryByLabelText('Name in this circle')).toBeNull()
  })

  it('looks the same for a circle that does not exist and one you are not in', async () => {
    fakeServer({ ...signedIn, 'GET /api/v1/circles/77': () => problem(404, 'NOT_FOUND', 'The requested resource was not found.') })
    renderApp('/circles/77')
    expect(await screen.findByRole('heading', { level: 1, name: "This page isn't here." })).toBeTruthy()
    expect(screen.getByRole('link', { name: 'Go to your circles' }).getAttribute('href')).toBe('/circles')
  })

  it('adds a person by name and shows their one-time invite link', async () => {
    const server = fakeServer({
      ...signedIn,
      'GET /api/v1/circles/5': () => jsonResponse(200, detail()),
      'POST /api/v1/circles/5/members': () => jsonResponse(201, member({ id: 33, displayName: 'Kabir', hasAccount: false })),
      'POST /api/v1/circles/5/members/33/invitation': () => jsonResponse(201, invitation),
    })
    const writeText = vi.fn(async () => {})
    vi.stubGlobal('navigator', { ...navigator, clipboard: { writeText } })
    renderApp('/circles/5')

    await userEvent.click(await screen.findByRole('button', { name: 'Add a person' }))
    await userEvent.type(screen.getByLabelText('Their name'), 'Kabir')
    await userEvent.click(screen.getByRole('button', { name: 'Add to circle' }))

    const done = await screen.findByRole('dialog', { name: 'Kabir is in the circle' })
    const link = within(done).getByLabelText('Invite link for Kabir') as HTMLInputElement
    expect(link.value).toBe(invitation.inviteUrl)
    expect(within(done).getByText(/It works once, until 2 Dec 2026/)).toBeTruthy()
    expect(server.calls('POST /api/v1/circles/5/members')[0].body).toEqual({ displayName: 'Kabir' })

    await userEvent.click(within(done).getByRole('button', { name: 'Copy link' }))
    expect(writeText).toHaveBeenCalledWith(invitation.inviteUrl)
    expect(await screen.findByText('Link copied')).toBeTruthy()
  })

  it('shows the server reason when a name is already taken', async () => {
    fakeServer({
      ...signedIn,
      'GET /api/v1/circles/5': () => jsonResponse(200, detail()),
      'POST /api/v1/circles/5/members': () =>
        problem(400, 'VALIDATION_FAILED', 'One or more fields are invalid.', [
          { field: 'displayName', message: 'Someone in this circle already has that name.' },
        ]),
    })
    renderApp('/circles/5')
    await userEvent.click(await screen.findByRole('button', { name: 'Add a person' }))
    await userEvent.type(screen.getByLabelText('Their name'), 'Meera')
    await userEvent.click(screen.getByRole('button', { name: 'Add to circle' }))
    expect(await screen.findByText('Someone in this circle already has that name.')).toBeTruthy()
  })

  it('lets an admin rename, promote and remove a member, asking before removing', async () => {
    const server = fakeServer({
      ...signedIn,
      'GET /api/v1/circles/5': () => jsonResponse(200, detail()),
      'PATCH /api/v1/circles/5/members/32': (request) =>
        jsonResponse(200, member({ ...meera, ...(request.body as Partial<Member>) })),
      'DELETE /api/v1/circles/5/members/32': () => jsonResponse(204),
    })
    renderApp('/circles/5')
    await userEvent.click(await screen.findByRole('button', { name: /^Manage Meera/ }))
    const dialog = screen.getByRole('dialog', { name: 'Meera' })

    const nameField = within(dialog).getByLabelText('Name in this circle')
    expect((within(dialog).getByRole('button', { name: 'Save' }) as HTMLButtonElement).disabled).toBe(true)
    await userEvent.clear(nameField)
    await userEvent.type(nameField, 'Meera K')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Save' }))
    await waitFor(() => expect(server.calls('PATCH /api/v1/circles/5/members/32')[0].body).toEqual({ displayName: 'Meera K' }))

    await userEvent.click(within(dialog).getByRole('button', { name: 'Make admin' }))
    await waitFor(() => expect(server.calls('PATCH /api/v1/circles/5/members/32')[1].body).toEqual({ role: 'ADMIN' }))

    await userEvent.click(within(dialog).getByRole('button', { name: 'Remove from circle' }))
    const confirm = await screen.findByRole('dialog', { name: 'Remove Meera?' })
    expect(server.calls('DELETE /api/v1/circles/5/members/32')).toHaveLength(0)
    await userEvent.click(within(confirm).getByRole('button', { name: 'Remove' }))
    await waitFor(() => expect(server.calls('DELETE /api/v1/circles/5/members/32')).toHaveLength(1))
    expect(await screen.findByText('Meera was removed')).toBeTruthy()
  })

  it('keeps the confirmation open and explains when the last admin tries to leave', async () => {
    fakeServer({
      ...signedIn,
      'GET /api/v1/circles/5': () => jsonResponse(200, detail()),
      'DELETE /api/v1/circles/5/members/30': () =>
        problem(409, 'LAST_ADMIN', 'A circle needs an admin. Make someone else an admin first, or delete the circle.'),
    })
    renderApp('/circles/5')
    await userEvent.click(await screen.findByRole('button', { name: /^Manage Asha Rao/ }))
    await userEvent.click(screen.getByRole('button', { name: 'Leave circle' }))
    const confirm = await screen.findByRole('dialog', { name: 'Leave Goa 2026?' })
    await userEvent.click(within(confirm).getByRole('button', { name: 'Leave circle' }))

    expect((await within(confirm).findByRole('alert')).textContent).toContain('A circle needs an admin.')
  })

  it('can cancel a pending invite link', async () => {
    const server = fakeServer({
      ...signedIn,
      'GET /api/v1/circles/5': () => jsonResponse(200, detail()),
      'DELETE /api/v1/circles/5/members/31/invitation': () => jsonResponse(204),
    })
    renderApp('/circles/5')
    await userEvent.click(await screen.findByRole('button', { name: /^Manage Rohit/ }))
    await userEvent.click(screen.getByRole('button', { name: 'Cancel link' }))

    expect(await screen.findByText('Link cancelled')).toBeTruthy()
    expect(server.calls('DELETE /api/v1/circles/5/members/31/invitation')).toHaveLength(1)
  })
})

describe('circle settings', () => {
  it('saves changes with the version it loaded', async () => {
    const server = fakeServer({
      ...signedIn,
      'GET /api/v1/circles/5': () => jsonResponse(200, detail()),
      'PATCH /api/v1/circles/5': () => jsonResponse(200, detail({ name: 'Goa 2027', version: 3 })),
    })
    renderApp('/circles/5/settings')

    const name = await screen.findByLabelText('Name')
    expect((screen.getByRole('button', { name: 'Save changes' }) as HTMLButtonElement).disabled).toBe(true)
    await userEvent.clear(name)
    await userEvent.type(name, 'Goa 2027')
    await userEvent.click(screen.getByRole('button', { name: 'Save changes' }))

    expect(await screen.findByText('Saved')).toBeTruthy()
    expect(server.calls('PATCH /api/v1/circles/5')[0].body).toEqual({
      name: 'Goa 2027',
      description: 'Four days by the sea',
      icon: 'sun',
      version: 2,
    })
  })

  it('tells the user when someone else changed the circle first', async () => {
    fakeServer({
      ...signedIn,
      'GET /api/v1/circles/5': () => jsonResponse(200, detail()),
      'PATCH /api/v1/circles/5': () => problem(409, 'CONFLICT_STALE_VERSION', 'This circle was changed by someone else.'),
    })
    renderApp('/circles/5/settings')
    const name = await screen.findByLabelText('Name')
    await userEvent.type(name, '!')
    await userEvent.click(screen.getByRole('button', { name: 'Save changes' }))

    expect((await screen.findByRole('alert')).textContent).toContain('Someone else changed this circle')
  })

  it('deletes only after the exact name is typed', async () => {
    const server = fakeServer({
      ...signedIn,
      'GET /api/v1/circles/5': () => jsonResponse(200, detail()),
      'DELETE /api/v1/circles/5': () => jsonResponse(204),
      'GET /api/v1/circles': () => jsonResponse(200, { items: [] }),
    })
    const router = renderApp('/circles/5/settings')
    await userEvent.click(await screen.findByRole('button', { name: 'Delete circle' }))
    const confirm = await screen.findByRole('dialog', { name: 'Delete Goa 2026?' })
    const button = within(confirm).getByRole('button', { name: 'Delete circle' }) as HTMLButtonElement
    expect(button.disabled).toBe(true)

    await userEvent.type(within(confirm).getByLabelText('Type "Goa 2026" to confirm'), 'Goa 202')
    expect(button.disabled).toBe(true)
    await userEvent.type(within(confirm).getByLabelText('Type "Goa 2026" to confirm'), '6')
    await userEvent.click(button)

    await waitFor(() => expect(router.state.location.pathname).toBe('/circles'))
    expect(server.calls('DELETE /api/v1/circles/5')[0].body).toEqual({ confirmName: 'Goa 2026' })
  })

  it('is closed to members who are not admins', async () => {
    fakeServer({ ...signedIn, 'GET /api/v1/circles/5': () => jsonResponse(200, detail({ yourRole: 'MEMBER' })) })
    renderApp('/circles/5/settings')
    expect(await screen.findByText('Only an admin of this circle can change its settings.')).toBeTruthy()
    expect(screen.queryByRole('button', { name: 'Delete circle' })).toBeNull()
  })
})

describe('join page', () => {
  const preview = () =>
    jsonResponse(200, { circleName: 'Goa 2026', invitedName: 'Rohit', invitedBy: 'Asha Rao', memberCount: 3 })

  it('shows a signed-in user what they are joining, then joins and opens the circle', async () => {
    const server = fakeServer({
      ...signedIn,
      'POST /api/v1/invitations/preview': preview,
      'POST /api/v1/invitations/accept': () => jsonResponse(200, { circleId: 5 }),
      'GET /api/v1/circles/5': () => jsonResponse(200, detail()),
    })
    const router = renderApp('/join#t=invite_token-1')

    expect(await screen.findByRole('heading', { level: 1, name: 'Join Goa 2026?' })).toBeTruthy()
    expect(screen.getByText(/invited you as/).textContent).toContain('Asha Rao invited you as Rohit. 3 people are in this circle.')
    // The token has been removed from the address.
    expect(router.state.location.hash).toBe('')

    await userEvent.click(screen.getByRole('button', { name: 'Join circle' }))
    expect(await screen.findByRole('heading', { level: 1, name: 'Goa 2026' })).toBeTruthy()
    expect(router.state.location.pathname).toBe('/circles/5')
    expect(server.calls('POST /api/v1/invitations/preview')[0].body).toEqual({ token: 'invite_token-1' })
    expect(server.calls('POST /api/v1/invitations/preview')[0].headers.Authorization).toBeUndefined()
    expect(server.calls('POST /api/v1/invitations/accept')[0].body).toEqual({ token: 'invite_token-1' })
  })

  it('carries the invitation through logging in', async () => {
    fakeServer({
      'POST /api/v1/invitations/preview': preview,
      'POST /api/v1/auth/login': () => jsonResponse(200, session()),
    })
    const router = renderApp('/join#t=invite_token-1')

    await userEvent.click(await screen.findByRole('link', { name: 'Log in' }))
    await userEvent.type(await screen.findByLabelText('Email'), 'asha@example.com')
    await userEvent.type(screen.getByLabelText('Password'), 'correct horse battery')
    await userEvent.click(screen.getByRole('button', { name: 'Log in' }))

    expect(await screen.findByRole('button', { name: 'Join circle' })).toBeTruthy()
    expect(router.state.location.pathname).toBe('/join')
  })

  it('explains a link that has expired, was used or was cancelled', async () => {
    fakeServer({
      ...signedIn,
      'POST /api/v1/invitations/preview': () => problem(410, 'INVITATION_UNUSABLE', 'This invite link has expired.'),
    })
    renderApp('/join#t=old')
    expect(await screen.findByRole('heading', { level: 1, name: "This invite link can't be used." })).toBeTruthy()
    expect(screen.getByText('Ask the person who invited you for a new link.')).toBeTruthy()
  })

  it('handles a link with no token, and a user who is already in the circle', async () => {
    fakeServer({
      ...signedIn,
      'POST /api/v1/invitations/preview': preview,
      'POST /api/v1/invitations/accept': () => problem(409, 'ALREADY_MEMBER', "You're already in this circle."),
    })
    renderApp('/join#t=tok')
    await userEvent.click(await screen.findByRole('button', { name: 'Join circle' }))
    expect(await screen.findByRole('heading', { level: 1, name: "You're already in this circle." })).toBeTruthy()
  })

  it('shows no join button when the link is incomplete', async () => {
    fakeServer(signedIn)
    renderApp('/join')
    expect(await screen.findByRole('heading', { level: 1, name: "This invite link can't be used." })).toBeTruthy()
    expect(screen.queryByRole('button', { name: 'Join circle' })).toBeNull()
  })
})
