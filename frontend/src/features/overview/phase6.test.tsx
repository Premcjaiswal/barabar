import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { formatWhen } from '../../lib/dates'
import { emptyPage, fakeServer, jsonResponse, pageOf, problem, renderApp, session, squareBalances } from '../../test/fakeServer'
import type { Activity } from '../activity/api'
import { describeActivity } from '../activity/wording'
import { setAccessToken } from '../auth/session'
import type { CircleDetail, CircleSummary, Member } from '../circles/api'
import type { Expense } from '../expenses/api'
import { paidByText, paidByYou } from '../expenses/wording'
import type { Overview } from './api'

/** Tests for what Phase 6 added: the overview, the activity timeline, and expense search. */

afterEach(() => {
  vi.unstubAllGlobals()
  setAccessToken(null)
})

function member(id: number, displayName: string, extra: Partial<Member> = {}): Member {
  return { id, displayName, role: 'MEMBER', status: 'ACTIVE', hasAccount: true, accountDeleted: false, isYou: false, invitePending: false, joinedAt: '2026-11-25T10:00:00Z', ...extra }
}

function summary(overrides: Partial<CircleSummary> = {}): CircleSummary {
  return {
    id: 5,
    name: 'Goa 2026',
    description: null,
    icon: 'sun',
    currency: 'INR',
    simplifyDebts: true,
    memberCount: 3,
    members: [],
    yourNetMinor: 620000,
    yourRole: 'ADMIN',
    version: 0,
    ...overrides,
  }
}

const goa: CircleDetail = {
  ...summary(),
  members: [member(30, 'Asha Rao', { isYou: true, role: 'ADMIN' }), member(31, 'Rohit'), member(32, 'Meera', { hasAccount: false })],
  yourMemberId: 30,
}

const flat: CircleDetail = {
  ...summary({ id: 9, name: 'Flat 4B', icon: 'home', memberCount: 2, yourNetMinor: -25000, yourRole: 'MEMBER' }),
  members: [member(40, 'Rohit', { role: 'ADMIN' }), member(41, 'Asha', { isYou: true })],
  yourMemberId: 41,
}

/** By default: in Goa, paid by Asha (the viewer), split three ways. */
function expense(overrides: Partial<Expense> = {}): Expense {
  return {
    id: 88,
    circleId: 5,
    circleName: 'Goa 2026',
    description: 'Dinner at the shack',
    amountMinor: 480000,
    paidBy: { id: 30, displayName: 'Asha Rao' },
    category: 'FOOD',
    expenseDate: '2026-11-20',
    note: null,
    splitType: 'EQUAL',
    recurringId: null,
    splits: [
      { memberId: 30, displayName: 'Asha Rao', shareMinor: 160000, splitValue: null },
      { memberId: 31, displayName: 'Rohit', shareMinor: 160000, splitValue: null },
      { memberId: 32, displayName: 'Meera', shareMinor: 160000, splitValue: null },
    ],
    yourShareMinor: 160000,
    yourNetMinor: 320000,
    createdBy: { id: 30, displayName: 'Asha Rao' },
    canEdit: true,
    version: 0,
    createdAt: '2026-11-20T10:00:00Z',
    updatedAt: '2026-11-20T10:00:00Z',
    deletedAt: null,
    ...overrides,
  }
}

/** In the flat, paid by Rohit: the viewer borrowed her half. */
const broadband = expense({
  id: 90,
  circleId: 9,
  circleName: 'Flat 4B',
  description: 'Broadband',
  amountMinor: 99900,
  paidBy: { id: 40, displayName: 'Rohit' },
  category: 'HOME',
  expenseDate: '2026-11-22',
  splits: [
    { memberId: 40, displayName: 'Rohit', shareMinor: 49950, splitValue: null },
    { memberId: 41, displayName: 'Asha', shareMinor: 49950, splitValue: null },
  ],
  yourShareMinor: 49950,
  yourNetMinor: -49950,
  createdBy: { id: 40, displayName: 'Rohit' },
  canEdit: false,
})

function overview(overrides: Partial<Overview> = {}): Overview {
  return {
    owedToYouMinor: 620000,
    youOweMinor: 25000,
    yourShareThisMonthMinor: 450000,
    month: '2026-11',
    circles: [summary({ id: 9, name: 'Flat 4B', icon: 'home', memberCount: 2, yourNetMinor: -25000 }), summary()],
    recentExpenses: [broadband, expense()],
    ...overrides,
  }
}

function activity(overrides: Partial<Activity> = {}): Activity {
  return {
    id: 421,
    circleId: 5,
    circleName: 'Goa 2026',
    type: 'EXPENSE_ADDED',
    actor: { id: 30, displayName: 'Asha Rao', isYou: true },
    entityType: 'EXPENSE',
    entityId: 88,
    details: { description: 'Dinner', amountMinor: 480000 },
    canRestore: false,
    createdAt: '2026-11-20T10:00:00Z',
    ...overrides,
  }
}

const signedIn = { 'POST /api/v1/auth/refresh': () => jsonResponse(200, session()) }

describe('small pieces', () => {
  it('works out from the figures whether the viewer paid', () => {
    expect(paidByYou(expense())).toBe(true)
    expect(paidByText(expense())).toBe('You paid ₹4,800.00')
    expect(paidByYou(broadband)).toBe(false)
    expect(paidByText(broadband)).toBe('Rohit paid ₹999.00')
    // Paid by someone else, and the viewer is not in the split at all.
    expect(paidByYou(expense({ paidBy: { id: 31, displayName: 'Rohit' }, yourShareMinor: 0, yourNetMinor: 0 }))).toBe(false)
    // Paid by the viewer for other people only.
    expect(paidByYou(expense({ yourShareMinor: 0, yourNetMinor: 480000 }))).toBe(true)
  })

  it('says when something happened in a way that suits a timeline grouped by day', () => {
    const now = new Date(2026, 10, 25, 15, 0, 0)
    const ago = (minutes: number) => new Date(now.getTime() - minutes * 60_000).toISOString()
    expect(formatWhen(ago(0), now)).toBe('just now')
    expect(formatWhen(ago(12), now)).toBe('12 min ago')
    expect(formatWhen(ago(59), now)).toBe('59 min ago')
    expect(formatWhen(ago(60), now)).toBe('1 h ago')
    expect(formatWhen(ago(359), now)).toBe('5 h ago')
    expect(formatWhen(ago(360), now)).toBe('09:00')
    expect(formatWhen('not a date', now)).toBe('')
  })

  it('turns each kind of activity into a sentence', () => {
    const by = (type: string, details: Activity['details'], extra: Partial<Activity> = {}) =>
      describeActivity(activity({ type, details, ...extra }), false)
    const rohit = { actor: { id: 31, displayName: 'Rohit', isYou: false } }

    expect(by('CIRCLE_CREATED', { name: 'Goa 2026' })).toBe('You started the circle Goa 2026')
    expect(by('CIRCLE_UPDATED', { name: 'Goa 2026' })).toBe("You changed the circle's settings")
    expect(by('MEMBER_ADDED', { name: 'Meera' })).toBe('You added Meera')
    expect(by('MEMBER_JOINED', { name: 'Rohit' }, rohit)).toBe('Rohit joined the circle')
    expect(by('MEMBER_RENAMED', { from: 'Rohit', to: 'Rohit V' })).toBe('You renamed Rohit to Rohit V')
    expect(by('MEMBER_ROLE_CHANGED', { name: 'Rohit', role: 'ADMIN' })).toBe('You made Rohit an admin')
    expect(by('MEMBER_ROLE_CHANGED', { name: 'Rohit', role: 'MEMBER' })).toBe("You removed Rohit's admin role")
    expect(by('MEMBER_LEFT', { name: 'Rohit' }, rohit)).toBe('Rohit left the circle')
    expect(by('MEMBER_REMOVED', { name: 'Meera' })).toBe('You removed Meera')
    expect(by('EXPENSE_ADDED', { description: 'Dinner', amountMinor: 480000 }, rohit)).toBe('Rohit added Dinner, ₹4,800.00')
    expect(by('EXPENSE_UPDATED', { description: 'Dinner', amountMinor: 500000 })).toBe('You changed Dinner, ₹5,000.00')
    expect(by('EXPENSE_DELETED', { description: 'Dinner', amountMinor: 480000 })).toBe('You deleted Dinner, ₹4,800.00')
    expect(by('EXPENSE_RESTORED', { description: 'Dinner', amountMinor: 480000 })).toBe('You restored Dinner, ₹4,800.00')
    const payment = { from: 'Rohit', to: 'Asha Rao', amountMinor: 240000 }
    expect(by('SETTLEMENT_RECORDED', payment, rohit)).toBe('Rohit recorded that Rohit paid Asha Rao, ₹2,400.00')
    expect(by('SETTLEMENT_DELETED', payment)).toBe('You deleted the record that Rohit paid Asha Rao, ₹2,400.00')
    expect(by('SETTLEMENT_RESTORED', payment)).toBe('You restored the record that Rohit paid Asha Rao, ₹2,400.00')
    // A type from a newer server, something the system did, and a mixed-circle timeline.
    expect(by('SOMETHING_FROM_A_NEWER_SERVER', {})).toBe('You made a change')
    expect(by('EXPENSE_ADDED', { description: 'Rent', amountMinor: 100 }, { actor: null })).toBe('Barabar added Rent, ₹1.00')
    expect(describeActivity(activity(), true)).toBe('You added Dinner, ₹4,800.00, in Goa 2026')
    expect(describeActivity(activity({ type: 'MEMBER_JOINED', ...rohit }), true)).toBe('Rohit joined Goa 2026')
  })
})

describe('overview', () => {
  it('states what you are owed and what you owe, lists your circles with balances, and the latest expenses', async () => {
    fakeServer({ ...signedIn, 'GET /api/v1/overview': () => jsonResponse(200, overview()) })
    renderApp('/overview')

    expect(await screen.findByRole('heading', { level: 1, name: 'Hello, Asha.' })).toBeTruthy()
    const main = screen.getByRole('main')
    // The greeting shows at once; the figures arrive with the data.
    expect((await within(main).findByText("You're owed")).nextElementSibling?.textContent).toBe('₹6,200.00')
    expect(within(main).getByText('You owe').nextElementSibling?.textContent).toBe('₹250.00')
    expect(within(main).getByText(/Your share in November/).textContent).toContain('₹4,500.00')

    const circles = within(main).getByRole('region', { name: 'Your circles' })
    const flatRow = within(circles).getByRole('link', { name: /Flat 4B/ })
    expect(flatRow.getAttribute('href')).toBe('/circles/9')
    expect(flatRow.textContent).toContain('you owe')
    expect(flatRow.textContent).toContain('₹250.00')
    expect(within(circles).getByRole('link', { name: /Goa 2026/ }).textContent).toContain("you're owed")

    const recent = within(main).getByRole('region', { name: 'Recent expenses' })
    const first = within(recent).getAllByRole('link')[0]
    expect(first.getAttribute('href')).toBe('/circles/9')
    expect(first.textContent).toContain('Flat 4B · Rohit paid ₹999.00')
    expect(first.textContent).toContain('you borrowed ₹499.50')
    expect(within(recent).getByRole('link', { name: 'See all expenses' }).getAttribute('href')).toBe('/expenses')
  })

  it('says all square when nothing is owed, and invites the first expense', async () => {
    fakeServer({
      ...signedIn,
      'GET /api/v1/overview': () =>
        jsonResponse(200, overview({ owedToYouMinor: 0, youOweMinor: 0, yourShareThisMonthMinor: 0, circles: [summary({ yourNetMinor: 0 })], recentExpenses: [] })),
    })
    renderApp('/overview')

    expect(await screen.findByText('All square. Nothing owed either way.')).toBeTruthy()
    expect(screen.getByText('No expenses yet')).toBeTruthy()
    expect(screen.getByRole('link', { name: /Goa 2026/ }).textContent).toContain('settled')
    expect(screen.queryByRole('link', { name: 'See all expenses' })).toBeNull()
  })

  it('welcomes someone with no circles and lets them start one or use an invite link', async () => {
    const server = fakeServer({ ...signedIn, 'POST /api/v1/circles': () => jsonResponse(201, summary({ id: 12, name: 'Trek' })) })
    const router = renderApp('/overview')

    expect(await screen.findByText('Welcome to Barabar')).toBeTruthy()
    expect(screen.queryByText("You're owed")).toBeNull()
    await userEvent.click(screen.getByRole('button', { name: 'Join a circle' }))
    expect(screen.getByRole('dialog').textContent).toContain('invite link')
    await userEvent.keyboard('{Escape}')

    await userEvent.click(screen.getByRole('button', { name: 'Start your first circle' }))
    const dialog = screen.getByRole('dialog', { name: 'New circle' })
    await userEvent.type(within(dialog).getByLabelText('Name'), 'Trek')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Create circle' }))
    await waitFor(() => expect(router.state.location.pathname).toBe('/circles/12'))
    expect(server.calls('POST /api/v1/circles')).toHaveLength(1)
  })

  it('offers a retry when it fails to load', async () => {
    const server = fakeServer({ ...signedIn, 'GET /api/v1/overview': () => problem(500, 'INTERNAL_ERROR', 'Something went wrong on our side.') })
    renderApp('/overview')

    expect(await screen.findByText("We couldn't load your overview.")).toBeTruthy()
    server.on('GET /api/v1/overview', () => jsonResponse(200, overview()))
    await userEvent.click(screen.getByRole('button', { name: 'Try again' }))
    expect(await screen.findByText("You're owed")).toBeTruthy()
  })

  it('adds an expense from the overview by choosing the circle first, then reloads the figures', async () => {
    const server = fakeServer({
      ...signedIn,
      'GET /api/v1/overview': () => jsonResponse(200, overview()),
      'GET /api/v1/circles/5': () => jsonResponse(200, goa),
      'POST /api/v1/circles/5/expenses': () => jsonResponse(201, expense({ id: 91, description: 'Taxi' })),
    })
    renderApp('/overview')

    await userEvent.click(await within(await screen.findByRole('main')).findByRole('button', { name: 'Add expense' }))
    const picker = screen.getByRole('dialog', { name: 'Add expense' })
    expect(within(picker).getByText('Which circle is it for?')).toBeTruthy()
    await userEvent.click(within(picker).getByRole('button', { name: /Goa 2026/ }))

    const form = await screen.findByRole('dialog', { name: 'Add expense' })
    await userEvent.type(await within(form).findByLabelText('What was it for?'), 'Taxi')
    await userEvent.type(within(form).getByLabelText('Amount'), '300')
    await userEvent.click(within(form).getByRole('button', { name: 'Add expense' }))

    expect(await screen.findByText('Expense added')).toBeTruthy()
    expect(server.calls('POST /api/v1/circles/5/expenses')[0].body).toMatchObject({ description: 'Taxi', amountMinor: 30000, paidByMemberId: 30 })
    // The overview is asked for again, so its figures cannot go stale after a write.
    await waitFor(() => expect(server.calls('GET /api/v1/overview').length).toBeGreaterThan(1))
  })

  it('goes straight to the form when there is only one circle, and explains when there is no one to split with', async () => {
    const server = fakeServer({
      ...signedIn,
      'GET /api/v1/overview': () => jsonResponse(200, overview({ circles: [summary()] })),
      'GET /api/v1/circles/5': () => jsonResponse(200, { ...goa, members: [goa.members[0]], memberCount: 1 }),
    })
    renderApp('/overview')

    await userEvent.click(await within(await screen.findByRole('main')).findByRole('button', { name: 'Add expense' }))
    const dialog = await screen.findByRole('dialog', { name: 'Add expense' })
    expect(await within(dialog).findByText(/It's just you in Goa 2026 so far/)).toBeTruthy()
    expect(within(dialog).getByRole('link', { name: 'Add a person first' }).getAttribute('href')).toBe('/circles/5')
    expect(server.calls('GET /api/v1/circles/5')).toHaveLength(1)
  })
})

describe('expense search', () => {
  const circleRoutes = {
    ...signedIn,
    'GET /api/v1/circles/5': () => jsonResponse(200, goa),
    'GET /api/v1/circles/5/balances': squareBalances,
    'GET /api/v1/circles/5/settlements': emptyPage,
    'GET /api/v1/circles/5/expenses': () => pageOf([expense()]),
  }

  it('searches a moment after typing stops and filters by category on the circle page', async () => {
    const server = fakeServer(circleRoutes)
    renderApp('/circles/5')

    const section = await screen.findByRole('region', { name: 'Expenses' })
    await within(section).findByText('Dinner at the shack')
    await userEvent.type(within(section).getByLabelText('Search'), 'dinner')
    await waitFor(() => expect(server.calls('GET /api/v1/circles/5/expenses').at(-1)?.query.q).toBe('dinner'))
    // One request for the finished word, not one per letter.
    expect(server.calls('GET /api/v1/circles/5/expenses').filter((c) => c.query.q !== undefined)).toHaveLength(1)

    await userEvent.click(within(section).getByRole('radio', { name: 'Travel' }))
    await waitFor(() =>
      expect(server.calls('GET /api/v1/circles/5/expenses').at(-1)?.query).toMatchObject({ q: 'dinner', category: 'TRAVEL', includeDeleted: 'false' }),
    )
    // The circle page keeps to search and category; the date range is on the full list.
    expect(within(section).queryByLabelText('From')).toBeNull()
    expect(within(section).getByRole('link', { name: 'See all expenses' }).getAttribute('href')).toBe('/circles/5/expenses')
  })

  it('says when nothing matches and clears the filters on request', async () => {
    const server = fakeServer(circleRoutes)
    renderApp('/circles/5')

    const section = await screen.findByRole('region', { name: 'Expenses' })
    await within(section).findByText('Dinner at the shack')
    server.on('GET /api/v1/circles/5/expenses', (request) => (request.query.category ? emptyPage() : pageOf([expense()])))
    await userEvent.click(within(section).getByRole('radio', { name: 'Shopping' }))

    expect(await within(section).findByText('No expenses match')).toBeTruthy()
    // The filters stay on screen so the search can be changed, not just cleared.
    expect(within(section).getByLabelText('Search')).toBeTruthy()
    await userEvent.click(within(section).getByRole('button', { name: 'Clear filters' }))
    expect(await within(section).findByText('Dinner at the shack')).toBeTruthy()
    expect((within(section).getByRole('radio', { name: 'All' }) as HTMLInputElement).checked).toBe(true)
  })

  it('has a full list page for a circle with a date range and deleted expenses', async () => {
    const server = fakeServer(circleRoutes)
    renderApp('/circles/5/expenses')

    expect(await screen.findByRole('heading', { level: 1, name: 'Expenses in Goa 2026' })).toBeTruthy()
    expect(screen.getByRole('link', { name: 'Goa 2026' }).getAttribute('href')).toBe('/circles/5')
    await screen.findByText('Dinner at the shack')

    await userEvent.type(screen.getByLabelText('From'), '2026-11-01')
    await userEvent.type(screen.getByLabelText('To'), '2026-11-30')
    await waitFor(() =>
      expect(server.calls('GET /api/v1/circles/5/expenses').at(-1)?.query).toMatchObject({ from: '2026-11-01', to: '2026-11-30' }),
    )
    await userEvent.click(screen.getByLabelText('Show deleted expenses'))
    await waitFor(() => expect(server.calls('GET /api/v1/circles/5/expenses').at(-1)?.query.includeDeleted).toBe('true'))
    expect(within(screen.getByRole('main')).getByRole('button', { name: 'Add expense' })).toBeTruthy()
  })

  it('lists every circle’s expenses on one page, naming the circle on each row', async () => {
    const server = fakeServer({ ...signedIn, 'GET /api/v1/expenses': () => pageOf([broadband, expense()]) })
    renderApp('/expenses')

    expect(await screen.findByRole('heading', { level: 1, name: 'All expenses' })).toBeTruthy()
    expect(await screen.findByText('Flat 4B · Rohit paid ₹999.00')).toBeTruthy()
    expect(screen.getByText('Goa 2026 · You paid ₹4,800.00')).toBeTruthy()
    // Adding needs a circle, and deleted expenses are restored in their own circle or from Activity.
    expect(within(screen.getByRole('main')).queryByRole('button', { name: 'Add expense' })).toBeNull()
    expect(screen.queryByLabelText('Show deleted expenses')).toBeNull()

    await userEvent.type(screen.getByLabelText('Search'), 'broad')
    await waitFor(() => expect(server.calls('GET /api/v1/expenses').at(-1)?.query.q).toBe('broad'))
  })

  it('opens an expense from the all-circles list using its own circle’s people', async () => {
    const server = fakeServer({
      ...signedIn,
      'GET /api/v1/expenses': () => pageOf([broadband, expense()]),
      'GET /api/v1/circles/9': () => jsonResponse(200, flat),
    })
    renderApp('/expenses')

    await userEvent.click(await screen.findByRole('button', { name: /Broadband/ }))
    const dialog = await screen.findByRole('dialog', { name: 'Broadband' })
    // In the flat the viewer is member 41: her own share is labelled "You".
    expect(within(dialog).getByText('You')).toBeTruthy()
    expect(within(dialog).getByText('Rohit paid · Split equally')).toBeTruthy()
    expect(within(dialog).queryByRole('button', { name: 'Edit' })).toBeNull()
    expect(server.calls('GET /api/v1/circles/9')).toHaveLength(1)
  })

  it('says so when there are no expenses anywhere', async () => {
    fakeServer({ ...signedIn, 'GET /api/v1/expenses': emptyPage })
    renderApp('/expenses')
    expect(await screen.findByText('No expenses yet')).toBeTruthy()
    expect(screen.queryByLabelText('Search')).toBeNull()
  })
})

describe('activity', () => {
  const circlesList = () => jsonResponse(200, { items: [summary(), summary({ id: 9, name: 'Flat 4B' })] })

  it('shows what happened across circles, grouped by day, newest first', async () => {
    const server = fakeServer({
      ...signedIn,
      'GET /api/v1/circles': circlesList,
      'GET /api/v1/activity': () =>
        jsonResponse(200, {
          items: [
            activity({ id: 430, circleId: 9, circleName: 'Flat 4B', actor: { id: 40, displayName: 'Rohit', isYou: false }, details: { description: 'Broadband', amountMinor: 99900 }, createdAt: '2026-11-22T09:00:00Z' }),
            activity({ id: 421 }),
            activity({ id: 420, type: 'MEMBER_ADDED', entityType: 'MEMBER', details: { name: 'Meera' }, createdAt: '2026-11-20T08:00:00Z' }),
          ],
          nextBefore: null,
        }),
    })
    renderApp('/activity')

    expect(await screen.findByText('Rohit added Broadband, ₹999.00, in Flat 4B')).toBeTruthy()
    expect(screen.getByText('You added Dinner, ₹4,800.00, in Goa 2026')).toBeTruthy()
    expect(screen.getByText('You added Meera, in Goa 2026')).toBeTruthy()
    // Two days, so two day headings, each a list of its own.
    expect(screen.getAllByRole('heading', { level: 2 }).map((h) => h.textContent)).toEqual(['22 Nov 2026', '20 Nov 2026'])
    expect(screen.getAllByRole('list')).toHaveLength(2)
    expect(server.calls('GET /api/v1/activity')[0].query).toEqual({ limit: '30' })
    expect(screen.queryByRole('button', { name: /Restore/ })).toBeNull()
    expect(screen.queryByRole('button', { name: 'Load earlier activity' })).toBeNull()
  })

  it('narrows to one circle, keeps the choice in the address, and drops the circle name from each line', async () => {
    const server = fakeServer({
      ...signedIn,
      'GET /api/v1/circles': circlesList,
      'GET /api/v1/activity': () => jsonResponse(200, { items: [activity()], nextBefore: null }),
      'GET /api/v1/circles/9/activity': () =>
        jsonResponse(200, { items: [activity({ id: 500, circleId: 9, circleName: 'Flat 4B', details: { description: 'Broadband', amountMinor: 99900 } })], nextBefore: null }),
    })
    const router = renderApp('/activity')

    await screen.findByText('You added Dinner, ₹4,800.00, in Goa 2026')
    await userEvent.click(screen.getByRole('radio', { name: 'Flat 4B' }))
    expect(await screen.findByText('You added Broadband, ₹999.00')).toBeTruthy()
    expect(router.state.location.search).toBe('?circle=9')
    expect(server.calls('GET /api/v1/circles/9/activity')).toHaveLength(1)

    await userEvent.click(screen.getByRole('radio', { name: 'All circles' }))
    expect(await screen.findByText('You added Dinner, ₹4,800.00, in Goa 2026')).toBeTruthy()
    expect(router.state.location.search).toBe('')
  })

  it('opens on the circle named in the address, as the link on a circle page does', async () => {
    const server = fakeServer({
      ...signedIn,
      'GET /api/v1/circles': circlesList,
      'GET /api/v1/circles/5/activity': () => jsonResponse(200, { items: [activity()], nextBefore: null }),
    })
    renderApp('/activity?circle=5')

    expect(await screen.findByText('You added Dinner, ₹4,800.00')).toBeTruthy()
    expect((screen.getByRole('radio', { name: 'Goa 2026' }) as HTMLInputElement).checked).toBe(true)
    expect(server.calls('GET /api/v1/activity')).toHaveLength(0)
  })

  it('loads earlier entries with the cursor the server gave', async () => {
    const server = fakeServer({
      ...signedIn,
      'GET /api/v1/circles': circlesList,
      'GET /api/v1/activity': (request) =>
        request.query.before === '410'
          ? jsonResponse(200, { items: [activity({ id: 400, details: { description: 'Earlier', amountMinor: 100 } })], nextBefore: null })
          : jsonResponse(200, { items: [activity()], nextBefore: 410 }),
    })
    renderApp('/activity')

    await userEvent.click(await screen.findByRole('button', { name: 'Load earlier activity' }))
    expect(await screen.findByText('You added Earlier, ₹1.00, in Goa 2026')).toBeTruthy()
    expect(server.calls('GET /api/v1/activity').at(-1)?.query).toEqual({ limit: '30', before: '410' })
    expect(screen.queryByRole('button', { name: 'Load earlier activity' })).toBeNull()
  })

  it('restores a deleted expense from its entry and reloads the timeline', async () => {
    const deleted = activity({ id: 440, type: 'EXPENSE_DELETED', canRestore: true })
    const server = fakeServer({
      ...signedIn,
      'GET /api/v1/circles': circlesList,
      'GET /api/v1/activity': () => jsonResponse(200, { items: [deleted], nextBefore: null }),
      'POST /api/v1/circles/5/expenses/88/restore': () => jsonResponse(200, expense()),
    })
    renderApp('/activity')

    const button = await screen.findByRole('button', { name: 'Restore: You deleted Dinner, ₹4,800.00, in Goa 2026' })
    server.on('GET /api/v1/activity', () =>
      jsonResponse(200, { items: [activity({ id: 441, type: 'EXPENSE_RESTORED' }), { ...deleted, canRestore: false }], nextBefore: null }),
    )
    await userEvent.click(button)

    expect(await screen.findByText('Expense restored')).toBeTruthy()
    expect(server.calls('POST /api/v1/circles/5/expenses/88/restore')).toHaveLength(1)
    expect(await screen.findByText('You restored Dinner, ₹4,800.00, in Goa 2026')).toBeTruthy()
    await waitFor(() => expect(screen.queryByRole('button', { name: /^Restore/ })).toBeNull())
  })

  it('restores a deleted payment through the settlements endpoint, and shows the reason if it cannot', async () => {
    const entry = activity({
      id: 450,
      type: 'SETTLEMENT_DELETED',
      entityType: 'SETTLEMENT',
      entityId: 14,
      details: { from: 'Rohit', to: 'Asha Rao', amountMinor: 240000 },
      canRestore: true,
    })
    const server = fakeServer({
      ...signedIn,
      'GET /api/v1/circles': circlesList,
      'GET /api/v1/activity': () => jsonResponse(200, { items: [entry], nextBefore: null }),
      'POST /api/v1/circles/5/settlements/14/restore': () => problem(404, 'NOT_FOUND', 'The requested resource was not found.'),
    })
    renderApp('/activity')

    await userEvent.click(await screen.findByRole('button', { name: /^Restore: You deleted the record that Rohit paid Asha Rao/ }))
    expect(await screen.findByText('The requested resource was not found.')).toBeTruthy()

    server.on('POST /api/v1/circles/5/settlements/14/restore', () => jsonResponse(200, {}))
    await userEvent.click(screen.getByRole('button', { name: /^Restore/ }))
    expect(await screen.findByText('Payment restored')).toBeTruthy()
    expect(server.calls('POST /api/v1/circles/5/settlements/14/restore')).toHaveLength(2)
  })

  it('says when nothing has happened, and hides the filter when there is only one circle', async () => {
    fakeServer({
      ...signedIn,
      'GET /api/v1/circles': () => jsonResponse(200, { items: [summary()] }),
      'GET /api/v1/activity': () => jsonResponse(200, { items: [], nextBefore: null }),
    })
    renderApp('/activity')

    expect(await screen.findByText('Nothing has happened yet')).toBeTruthy()
    expect(screen.queryByRole('radio')).toBeNull()
  })

  it('offers a retry when the timeline fails to load', async () => {
    const server = fakeServer({
      ...signedIn,
      'GET /api/v1/circles': circlesList,
      'GET /api/v1/activity': () => problem(500, 'INTERNAL_ERROR', 'Something went wrong on our side.'),
    })
    renderApp('/activity')

    expect(await screen.findByText("We couldn't load the activity.")).toBeTruthy()
    server.on('GET /api/v1/activity', () => jsonResponse(200, { items: [activity()], nextBefore: null }))
    await userEvent.click(screen.getByRole('button', { name: 'Try again' }))
    expect(await screen.findByText('You added Dinner, ₹4,800.00, in Goa 2026')).toBeTruthy()
  })
})

describe('navigation after Phase 6', () => {
  it('links to the overview and activity, and the circle page links to its own activity', async () => {
    fakeServer({
      ...signedIn,
      'GET /api/v1/circles/5': () => jsonResponse(200, goa),
      'GET /api/v1/circles/5/balances': squareBalances,
      'GET /api/v1/circles/5/settlements': emptyPage,
      'GET /api/v1/circles/5/expenses': emptyPage,
    })
    renderApp('/circles/5')

    expect((await screen.findByRole('link', { name: 'Activity in this circle' })).getAttribute('href')).toBe('/activity?circle=5')
    const rail = screen.getAllByRole('navigation', { name: 'Main' })[0]
    expect(within(rail).getByRole('link', { name: 'Overview' }).getAttribute('href')).toBe('/overview')
    expect(within(rail).getByRole('link', { name: 'Activity' }).getAttribute('href')).toBe('/activity')
    expect(within(rail).queryByRole('link', { name: 'Home' })).toBeNull()
    expect(within(rail).getByRole('link', { name: 'Insights' }).getAttribute('href')).toBe('/insights')
  })
})
