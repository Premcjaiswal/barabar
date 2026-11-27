import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { todayIso } from '../../lib/dates'
import { emptyPage, fakeServer, jsonResponse, pageOf, problem, renderApp, session, squareBalances } from '../../test/fakeServer'
import type { Activity } from '../activity/api'
import { describeActivity } from '../activity/wording'
import { setAccessToken } from '../auth/session'
import type { CircleDetail, CircleSummary, Member } from '../circles/api'
import type { Expense } from '../expenses/api'
import type { Recurring } from '../recurring/api'
import { presetRange, rangeProblem } from './api'
import type { Insights } from './api'

/** Tests for what Phase 7 added: insights, the CSV download, and repeating expenses. */

afterEach(() => {
  vi.unstubAllGlobals()
  vi.restoreAllMocks()
  setAccessToken(null)
})

function member(id: number, displayName: string, extra: Partial<Member> = {}): Member {
  return { id, displayName, role: 'MEMBER', status: 'ACTIVE', hasAccount: true, accountDeleted: false, isYou: false, invitePending: false, joinedAt: '2026-11-25T10:00:00Z', ...extra }
}

function summary(overrides: Partial<CircleSummary> = {}): CircleSummary {
  return { id: 5, name: 'Flat 4B', description: null, icon: 'home', currency: 'INR', simplifyDebts: true, memberCount: 3, members: [], yourNetMinor: 0, yourRole: 'ADMIN', version: 0, ...overrides }
}

const circle: CircleDetail = {
  ...summary(),
  members: [member(30, 'Asha Rao', { isYou: true, role: 'ADMIN' }), member(31, 'Rohit'), member(32, 'Meera', { hasAccount: false })],
  yourMemberId: 30,
}

function insights(overrides: Partial<Insights> = {}): Insights {
  return {
    from: '2026-06-01',
    to: '2026-11-26',
    totalShareMinor: 937750,
    byCategory: [
      { category: 'TRAVEL', shareMinor: 520000, basisPoints: 5545 },
      { category: 'FOOD', shareMinor: 300000, basisPoints: 3199 },
      { category: 'HOME', shareMinor: 117750, basisPoints: 1256 },
      { category: 'SHOPPING', shareMinor: 0, basisPoints: 0 },
      { category: 'ENTERTAINMENT', shareMinor: 0, basisPoints: 0 },
      { category: 'OTHER', shareMinor: 0, basisPoints: 0 },
    ],
    byMonth: [
      { month: '2026-06', shareMinor: 0 },
      { month: '2026-07', shareMinor: 0 },
      { month: '2026-08', shareMinor: 400000 },
      { month: '2026-09', shareMinor: 0 },
      { month: '2026-10', shareMinor: 117750 },
      { month: '2026-11', shareMinor: 420000 },
    ],
    byCircle: [
      { circleId: 9, circleName: 'Goa 2026', shareMinor: 720000 },
      { circleId: 5, circleName: 'Flat 4B', shareMinor: 217750 },
    ],
    ...overrides,
  }
}

function recurring(overrides: Partial<Recurring> = {}): Recurring {
  return {
    id: 3,
    circleId: 5,
    description: 'Rent',
    amountMinor: 3000000,
    paidBy: { id: 30, displayName: 'Asha Rao' },
    category: 'HOME',
    note: null,
    splitType: 'EQUAL',
    participants: [
      { memberId: 30, displayName: 'Asha Rao', value: null },
      { memberId: 31, displayName: 'Rohit', value: null },
      { memberId: 32, displayName: 'Meera', value: null },
    ],
    frequency: 'MONTHLY',
    startDate: '2026-11-01',
    endDate: null,
    nextRunDate: '2026-12-01',
    status: 'ACTIVE',
    needsAttention: false,
    createdBy: { id: 30, displayName: 'Asha Rao' },
    canEdit: true,
    version: 4,
    ...overrides,
  }
}

const signedIn = { 'POST /api/v1/auth/refresh': () => jsonResponse(200, session()) }
const twoCircles = () => jsonResponse(200, { items: [summary(), summary({ id: 9, name: 'Goa 2026' })] })

const circlePage = {
  ...signedIn,
  'GET /api/v1/circles/5': () => jsonResponse(200, circle),
  'GET /api/v1/circles/5/balances': squareBalances,
  'GET /api/v1/circles/5/settlements': emptyPage,
  'GET /api/v1/circles/5/expenses': emptyPage,
  'GET /api/v1/circles/5/recurring': () => jsonResponse(200, { items: [] }),
}

describe('small pieces', () => {
  it('turns a preset into dates, counting the current month as one of the months', () => {
    const now = new Date(2026, 10, 26)
    expect(presetRange('THIS_MONTH', now)).toEqual({ from: '2026-11-01', to: '2026-11-26' })
    expect(presetRange('LAST_3', now)).toEqual({ from: '2026-09-01', to: '2026-11-26' })
    expect(presetRange('LAST_6', now)).toEqual({ from: '2026-06-01', to: '2026-11-26' })
    expect(presetRange('THIS_YEAR', now)).toEqual({ from: '2026-01-01', to: '2026-11-26' })
    // Across a year boundary.
    expect(presetRange('LAST_6', new Date(2026, 0, 15))).toEqual({ from: '2025-08-01', to: '2026-01-15' })
    expect(presetRange('LAST_3', new Date(2026, 1, 28))).toEqual({ from: '2025-12-01', to: '2026-02-28' })
  })

  it('knows which custom ranges cannot be used', () => {
    expect(rangeProblem('', '2026-11-26')).toBe('Choose both dates.')
    expect(rangeProblem('2026-11-26', '2026-11-20')).toBe("The end date can't be before the start date.")
    expect(rangeProblem('2024-11-26', '2026-11-26')).toBeNull()
    expect(rangeProblem('2024-11-25', '2026-11-26')).toBe('Choose a period of 24 months or less.')
    expect(rangeProblem('2026-11-26', '2026-11-26')).toBeNull()
  })

  it('describes what happens to repeating expenses in the timeline', () => {
    const entry = (type: string, extra: Partial<Activity> = {}): Activity => ({
      id: 1,
      circleId: 5,
      circleName: 'Flat 4B',
      type,
      actor: { id: 30, displayName: 'Asha Rao', isYou: true },
      entityType: 'RECURRING',
      entityId: 3,
      details: { description: 'Rent', amountMinor: 3000000, frequency: 'MONTHLY' },
      canRestore: false,
      createdAt: '2026-11-25T10:00:00Z',
      ...extra,
    })
    expect(describeActivity(entry('RECURRING_CREATED'), false)).toBe('You set Rent, ₹30,000.00 to repeat every month')
    expect(describeActivity(entry('RECURRING_CREATED', { details: { description: 'Milk', amountMinor: 6000, frequency: 'WEEKLY' } }), false)).toBe(
      'You set Milk, ₹60.00 to repeat every week',
    )
    expect(describeActivity(entry('RECURRING_UPDATED'), false)).toBe('You changed the repeating expense Rent, ₹30,000.00')
    expect(describeActivity(entry('RECURRING_PAUSED'), false)).toBe('You paused the repeating expense Rent, ₹30,000.00')
    expect(describeActivity(entry('RECURRING_RESUMED'), false)).toBe('You resumed the repeating expense Rent, ₹30,000.00')
    expect(describeActivity(entry('RECURRING_DELETED'), true)).toBe('You deleted the repeating expense Rent, ₹30,000.00, in Flat 4B')
    // Things the system did have no actor, and the sentence does not invent one.
    expect(describeActivity(entry('RECURRING_ENDED', { actor: null }), false)).toBe('The repeating expense Rent, ₹30,000.00 reached its end date')
    expect(describeActivity(entry('RECURRING_NEEDS_ATTENTION', { actor: null }), false)).toBe(
      'The repeating expense Rent, ₹30,000.00 was paused because someone in it has left',
    )
    expect(
      describeActivity(entry('EXPENSE_ADDED', { actor: null, entityType: 'EXPENSE', details: { description: 'Rent', amountMinor: 3000000, repeating: true } }), true),
    ).toBe('Rent, ₹30,000.00 was added because it repeats, in Flat 4B')
  })
})

describe('insights', () => {
  it('asks for the last six months by default and shows the total, categories, months and circles', async () => {
    const server = fakeServer({ ...signedIn, 'GET /api/v1/circles': twoCircles, 'GET /api/v1/insights': () => jsonResponse(200, insights()) })
    renderApp('/insights')

    expect(await screen.findByRole('heading', { level: 1, name: 'Insights' })).toBeTruthy()
    expect(await screen.findByText('₹9,377.50')).toBeTruthy()
    expect(screen.getByText('1 Jun 2026 to 26 Nov 2026')).toBeTruthy()
    expect(server.calls('GET /api/v1/insights')[0].query).toEqual(presetRange('LAST_6'))

    const categories = within(screen.getByRole('region', { name: 'By category' })).getAllByRole('listitem')
    expect(categories).toHaveLength(6)
    expect(categories[0].textContent).toContain('Travel')
    expect(categories[0].textContent).toContain('₹5,200.00')
    expect(categories[0].textContent).toContain('55.5%')
    expect(categories[2].textContent).toContain('12.6%')
    expect(categories[5].textContent).toContain('0.0%')

    const circles = screen.getByRole('region', { name: 'By circle' })
    expect(within(circles).getByText('Goa 2026')).toBeTruthy()
    expect(within(circles).getByText('₹2,177.50')).toBeTruthy()
  })

  it('gives every month a bar that can be focused and names its amount, and the same figures as a table', async () => {
    fakeServer({ ...signedIn, 'GET /api/v1/circles': twoCircles, 'GET /api/v1/insights': () => jsonResponse(200, insights()) })
    renderApp('/insights')

    const months = await screen.findByRole('region', { name: 'By month' })
    const bars = within(months).getAllByRole('img')
    expect(bars.map((b) => b.getAttribute('aria-label'))).toEqual([
      'June 2026: ₹0.00',
      'July 2026: ₹0.00',
      'August 2026: ₹4,000.00',
      'September 2026: ₹0.00',
      'October 2026: ₹1,177.50',
      'November 2026: ₹4,200.00',
    ])
    // Reachable from the keyboard, including the months with nothing.
    expect(bars.every((b) => b.getAttribute('tabindex') === '0')).toBe(true)

    const table = within(months).getByRole('table', { name: 'Your share for each month' })
    const rows = within(table).getAllByRole('row')
    expect(rows).toHaveLength(7)
    expect(rows[3].textContent).toBe('August 2026₹4,000.00')
    expect(within(table).getAllByRole('rowheader')).toHaveLength(6)
  })

  it('changes the period and the circle, asking the server each time', async () => {
    const server = fakeServer({ ...signedIn, 'GET /api/v1/circles': twoCircles, 'GET /api/v1/insights': () => jsonResponse(200, insights()) })
    renderApp('/insights')
    await screen.findByText('₹9,377.50')

    await userEvent.click(screen.getByRole('radio', { name: 'This month' }))
    await waitFor(() => expect(server.calls('GET /api/v1/insights').at(-1)?.query).toEqual(presetRange('THIS_MONTH')))
    await userEvent.click(screen.getByRole('radio', { name: 'Goa 2026' }))
    await waitFor(() => expect(server.calls('GET /api/v1/insights').at(-1)?.query).toEqual({ ...presetRange('THIS_MONTH'), circleId: '9' }))
    await userEvent.click(screen.getByRole('radio', { name: 'All circles' }))
    await waitFor(() => expect(server.calls('GET /api/v1/insights').at(-1)?.query.circleId).toBeUndefined())
  })

  it('takes a custom range, and asks only once the two dates make sense', async () => {
    const server = fakeServer({ ...signedIn, 'GET /api/v1/circles': twoCircles, 'GET /api/v1/insights': () => jsonResponse(200, insights()) })
    renderApp('/insights')
    await screen.findByText('₹9,377.50')
    const before = server.calls('GET /api/v1/insights').length

    await userEvent.click(screen.getByRole('radio', { name: 'Custom' }))
    expect(screen.getByText('Choose a period')).toBeTruthy()
    await userEvent.type(screen.getByLabelText('From'), '2023-01-01')
    expect(await screen.findByText('Choose a period of 24 months or less.')).toBeTruthy()
    expect(server.calls('GET /api/v1/insights')).toHaveLength(before)

    await userEvent.clear(screen.getByLabelText('From'))
    await userEvent.type(screen.getByLabelText('From'), '2026-03-01')
    await waitFor(() => expect(server.calls('GET /api/v1/insights').at(-1)?.query).toEqual({ from: '2026-03-01', to: todayIso() }))
    expect(screen.queryByText('Choose a period of 24 months or less.')).toBeNull()
  })

  it('says when there was no spending, hides the circle filter with one circle, and offers a retry on failure', async () => {
    const server = fakeServer({
      ...signedIn,
      'GET /api/v1/circles': () => jsonResponse(200, { items: [summary()] }),
      'GET /api/v1/insights': () =>
        jsonResponse(200, insights({ totalShareMinor: 0, byCircle: [], byCategory: insights().byCategory.map((c) => ({ ...c, shareMinor: 0, basisPoints: 0 })) })),
    })
    renderApp('/insights')

    expect(await screen.findByText('No spending in this period')).toBeTruthy()
    expect(screen.getByText('₹0.00')).toBeTruthy()
    expect(screen.queryByRole('region', { name: 'By category' })).toBeNull()
    expect(screen.queryByRole('group', { name: 'Circle' })).toBeNull()

    server.on('GET /api/v1/insights', () => problem(500, 'INTERNAL_ERROR', 'Something went wrong on our side.'))
    await userEvent.click(screen.getByRole('radio', { name: 'This year' }))
    expect(await screen.findByText("We couldn't load your insights.")).toBeTruthy()
    server.on('GET /api/v1/insights', () => jsonResponse(200, insights()))
    await userEvent.click(screen.getByRole('button', { name: 'Try again' }))
    expect(await screen.findByText('₹9,377.50')).toBeTruthy()
  })
})

describe('downloading your data', () => {
  it('fetches the CSV with the session and saves it as a dated file that Excel will read as UTF-8', async () => {
    const csv = 'type,circle,date\r\nEXPENSE,Flat 4B,2026-11-20\r\n'
    const server = fakeServer({
      ...signedIn,
      'GET /api/v1/me/export.csv': () => new Response(csv, { status: 200, headers: { 'Content-Type': 'text/csv; charset=UTF-8' } }),
    })
    const saved: Blob[] = []
    vi.stubGlobal('URL', Object.assign(URL, { createObjectURL: vi.fn((blob: Blob) => (saved.push(blob), 'blob:test')), revokeObjectURL: vi.fn() }))
    const clicked: Array<{ download: string; href: string }> = []
    vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(function (this: HTMLAnchorElement) {
      clicked.push({ download: this.download, href: this.href })
    })
    renderApp('/account')

    await userEvent.click(await screen.findByRole('button', { name: 'Download as CSV' }))
    expect(await screen.findByText('Your data was downloaded')).toBeTruthy()

    const call = server.calls('GET /api/v1/me/export.csv')[0]
    expect(call.headers.Authorization).toBe('Bearer access-1')
    expect(clicked).toEqual([{ download: `barabar-export-${todayIso()}.csv`, href: 'blob:test' }])
    expect(saved[0].type).toBe('text/csv;charset=utf-8')
    // The byte-order mark comes first: EF BB BF.
    const bytes = new Uint8Array(
      await new Promise<ArrayBuffer>((resolve) => {
        const reader = new FileReader()
        reader.onload = () => resolve(reader.result as ArrayBuffer)
        reader.readAsArrayBuffer(saved[0])
      }),
    )
    expect(Array.from(bytes.slice(0, 3))).toEqual([0xef, 0xbb, 0xbf])
    expect(new TextDecoder().decode(bytes.slice(3))).toBe(csv)
    expect(URL.revokeObjectURL).toHaveBeenCalledWith('blob:test')
  })

  it('says why when the download fails, and saves nothing', async () => {
    fakeServer({
      ...signedIn,
      'GET /api/v1/me/export.csv': () => problem(500, 'INTERNAL_ERROR', 'Something went wrong on our side.'),
    })
    const click = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => {})
    renderApp('/account')

    await userEvent.click(await screen.findByRole('button', { name: 'Download as CSV' }))
    expect(await screen.findByText('Something went wrong on our side.')).toBeTruthy()
    expect(click).not.toHaveBeenCalled()
  })
})

describe('repeating expenses page', () => {
  const page = {
    ...circlePage,
    'GET /api/v1/circles/5/recurring': () =>
      jsonResponse(200, {
        items: [
          recurring(),
          recurring({ id: 4, description: 'Milk', amountMinor: 6000, frequency: 'WEEKLY', paidBy: { id: 31, displayName: 'Rohit' }, status: 'PAUSED', canEdit: false, participants: recurring().participants.slice(0, 2) }),
          recurring({ id: 5, description: 'Cleaner', status: 'PAUSED', needsAttention: true }),
          recurring({ id: 6, description: 'Summer club', status: 'ENDED', endDate: '2026-08-31' }),
        ],
      }),
  }

  it('lists what repeats, when it is next due and its state, with actions only where allowed', async () => {
    fakeServer(page)
    renderApp('/circles/5/recurring')

    expect(await screen.findByRole('heading', { level: 1, name: 'Repeating expenses' })).toBeTruthy()
    expect(screen.getByRole('link', { name: 'Flat 4B' }).getAttribute('href')).toBe('/circles/5')
    const items = await screen.findAllByRole('listitem')
    expect(items).toHaveLength(4)

    expect(items[0].textContent).toContain('Rent')
    expect(items[0].textContent).toContain('₹30,000.00 · Monthly · you pay · split between 3')
    expect(items[0].textContent).toContain('Active')
    expect(items[0].textContent).toContain('Next on 1 Dec 2026')
    expect(within(items[0]).getByRole('button', { name: 'Pause Rent' })).toBeTruthy()

    expect(items[1].textContent).toContain('₹60.00 · Weekly · Rohit pays · split between 2')
    expect(items[1].textContent).toContain('Paused. Nothing is added until you resume it.')
    // Someone else's, and the viewer may not change it.
    expect(within(items[1]).queryByRole('button')).toBeNull()

    expect(items[2].textContent).toContain('Needs attention')
    expect(items[2].textContent).toContain('Someone in it has left the circle. Edit who it is split between, then resume it.')
    expect(within(items[2]).getByRole('button', { name: 'Resume Cleaner' })).toBeTruthy()

    expect(items[3].textContent).toContain('Ended on 31 Aug 2026')
    expect(within(items[3]).queryByRole('button', { name: /Pause|Resume/ })).toBeNull()
    expect(within(items[3]).getByRole('button', { name: 'Edit Summer club' })).toBeTruthy()
  })

  it('pauses and resumes, and shows the server reason when resuming is refused', async () => {
    const server = fakeServer({
      ...page,
      'POST /api/v1/circles/5/recurring/3/pause': () => jsonResponse(200, recurring({ status: 'PAUSED' })),
      'POST /api/v1/circles/5/recurring/5/resume': () =>
        problem(400, 'SPLIT_INVALID', 'Someone in this repeating expense has left the circle. Edit it before resuming.'),
    })
    renderApp('/circles/5/recurring')

    await userEvent.click(await screen.findByRole('button', { name: 'Pause Rent' }))
    expect(await screen.findByText('Rent is paused')).toBeTruthy()
    expect(server.calls('POST /api/v1/circles/5/recurring/3/pause')).toHaveLength(1)
    // The list is asked for again after the change.
    await waitFor(() => expect(server.calls('GET /api/v1/circles/5/recurring').length).toBeGreaterThan(1))

    await userEvent.click(screen.getByRole('button', { name: 'Resume Cleaner' }))
    expect(await screen.findByText('Someone in this repeating expense has left the circle. Edit it before resuming.')).toBeTruthy()
  })

  it('asks before deleting and explains that past expenses stay', async () => {
    const server = fakeServer({ ...page, 'DELETE /api/v1/circles/5/recurring/3': () => jsonResponse(204) })
    renderApp('/circles/5/recurring')

    await userEvent.click(await screen.findByRole('button', { name: 'Delete Rent' }))
    const confirm = screen.getByRole('dialog', { name: 'Delete "Rent"?' })
    expect(within(confirm).getByText(/The expenses it has already added stay where they are/)).toBeTruthy()
    expect(server.calls('DELETE /api/v1/circles/5/recurring/3')).toHaveLength(0)
    await userEvent.click(within(confirm).getByRole('button', { name: 'Delete repeating expense' }))
    expect(await screen.findByText('Repeating expense deleted')).toBeTruthy()
    expect(server.calls('DELETE /api/v1/circles/5/recurring/3')).toHaveLength(1)
  })

  it('adds one with the usual form, set to repeat monthly from today', async () => {
    const server = fakeServer({ ...circlePage, 'POST /api/v1/circles/5/recurring': () => jsonResponse(201, recurring()) })
    renderApp('/circles/5/recurring')

    expect(await screen.findByText('No repeating expenses')).toBeTruthy()
    await userEvent.click(screen.getByRole('button', { name: 'Add repeating expense' }))
    const dialog = screen.getByRole('dialog', { name: 'Add repeating expense' })
    // No "doesn't repeat" here: this form only makes repeating expenses.
    const repeat = within(dialog).getByRole('group', { name: 'Repeat' })
    expect(within(repeat).getAllByRole('radio').map((r) => r.parentElement?.textContent)).toEqual(['Every week', 'Every month'])
    expect((within(repeat).getByRole('radio', { name: 'Every month' }) as HTMLInputElement).checked).toBe(true)
    expect((within(dialog).getByLabelText('Starts on') as HTMLInputElement).value).toBe(todayIso())
    expect(within(dialog).getByText("Today's expense is added straight away.")).toBeTruthy()

    await userEvent.type(within(dialog).getByLabelText('What was it for?'), 'Rent')
    await userEvent.type(within(dialog).getByLabelText('Amount'), '30000')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Add repeating expense' }))

    expect(await screen.findByText('Repeating expense added')).toBeTruthy()
    const body = server.calls('POST /api/v1/circles/5/recurring')[0].body as Record<string, unknown>
    expect(body).toEqual({
      description: 'Rent',
      amountMinor: 3000000,
      paidByMemberId: 30,
      category: 'HOME',
      note: null,
      splitType: 'EQUAL',
      participants: [
        { memberId: 30, value: null },
        { memberId: 31, value: null },
        { memberId: 32, value: null },
      ],
      frequency: 'MONTHLY',
      endDate: null,
      startDate: todayIso(),
    })
  })

  it('edits one prefilled, without a date to change, and sends the version it loaded', async () => {
    const template = recurring({ splitType: 'PERCENT', participants: [
      { memberId: 30, displayName: 'Asha Rao', value: 5000 },
      { memberId: 31, displayName: 'Rohit', value: 5000 },
    ], endDate: '2027-03-31' })
    const server = fakeServer({
      ...circlePage,
      'GET /api/v1/circles/5/recurring': () => jsonResponse(200, { items: [template] }),
      'PUT /api/v1/circles/5/recurring/3': () => jsonResponse(200, template),
    })
    renderApp('/circles/5/recurring')

    await userEvent.click(await screen.findByRole('button', { name: 'Edit Rent' }))
    const dialog = screen.getByRole('dialog', { name: 'Edit repeating expense' })
    expect((within(dialog).getByLabelText('What was it for?') as HTMLInputElement).value).toBe('Rent')
    expect((within(dialog).getByLabelText('Amount') as HTMLInputElement).value).toBe('30,000.00')
    expect((within(dialog).getByLabelText('Your percentage') as HTMLInputElement).value).toBe('50')
    expect((within(dialog).getByLabelText('Ends on (optional)') as HTMLInputElement).value).toBe('2027-03-31')
    expect(within(dialog).queryByLabelText('Starts on')).toBeNull()
    expect(within(dialog).getByText(/The next one is on 1 Dec 2026\. Changes apply from then on/)).toBeTruthy()

    await userEvent.click(within(within(dialog).getByRole('group', { name: 'Repeat' })).getByRole('radio', { name: 'Every week' }))
    await userEvent.click(within(dialog).getByRole('button', { name: 'Save changes' }))

    expect(await screen.findByText('Repeating expense saved')).toBeTruthy()
    const body = server.calls('PUT /api/v1/circles/5/recurring/3')[0].body as Record<string, unknown>
    expect(body).toMatchObject({ frequency: 'WEEKLY', endDate: '2027-03-31', version: 4, splitType: 'PERCENT' })
    expect(body).not.toHaveProperty('startDate')
    expect(body).not.toHaveProperty('expenseDate')
  })
})

describe('repeating from the expense form', () => {
  it('turns an expense into a repeating one with the Repeat control, and sends it to the repeating endpoint', async () => {
    const server = fakeServer({ ...circlePage, 'POST /api/v1/circles/5/recurring': () => jsonResponse(201, recurring()) })
    renderApp('/circles/5')

    await userEvent.click(await within(await screen.findByRole('main')).findByRole('button', { name: 'Add expense' }))
    const dialog = screen.getByRole('dialog', { name: 'Add expense' })
    await userEvent.type(within(dialog).getByLabelText('What was it for?'), 'Milk')
    await userEvent.type(within(dialog).getByLabelText('Amount'), '60')
    await userEvent.click(within(dialog).getByRole('button', { name: 'More options' }))

    const repeat = within(dialog).getByRole('group', { name: 'Repeat' })
    expect((within(repeat).getByRole('radio', { name: "Doesn't repeat" }) as HTMLInputElement).checked).toBe(true)
    expect(within(dialog).queryByLabelText('Ends on (optional)')).toBeNull()
    await userEvent.click(within(repeat).getByRole('radio', { name: 'Every week' }))

    // The date becomes the day it starts, and an end date can be given.
    expect(within(dialog).getByLabelText('Starts on')).toBeTruthy()
    expect(within(dialog).queryByLabelText('Date')).toBeNull()
    await userEvent.type(within(dialog).getByLabelText('Ends on (optional)'), '2027-12-31')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Add repeating expense' }))

    expect(await screen.findByText('Repeating expense added')).toBeTruthy()
    expect(server.calls('POST /api/v1/circles/5/expenses')).toHaveLength(0)
    expect(server.calls('POST /api/v1/circles/5/recurring')[0].body).toMatchObject({
      description: 'Milk',
      amountMinor: 6000,
      frequency: 'WEEKLY',
      startDate: todayIso(),
      endDate: '2027-12-31',
    })
  })

  it('will not start a repeating expense in the past, or end it before it starts', async () => {
    const server = fakeServer(circlePage)
    renderApp('/circles/5')

    await userEvent.click(await within(await screen.findByRole('main')).findByRole('button', { name: 'Add expense' }))
    const dialog = screen.getByRole('dialog', { name: 'Add expense' })
    await userEvent.type(within(dialog).getByLabelText('What was it for?'), 'Milk')
    await userEvent.type(within(dialog).getByLabelText('Amount'), '60')
    await userEvent.click(within(dialog).getByRole('button', { name: 'More options' }))
    await userEvent.click(within(dialog).getByRole('radio', { name: 'Every week' }))

    await userEvent.clear(within(dialog).getByLabelText('Starts on'))
    await userEvent.type(within(dialog).getByLabelText('Starts on'), '2020-01-01')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Add repeating expense' }))
    expect(within(dialog).getByText('A repeating expense starts today or later.')).toBeTruthy()

    await userEvent.clear(within(dialog).getByLabelText('Starts on'))
    await userEvent.type(within(dialog).getByLabelText('Starts on'), '2030-06-01')
    await userEvent.type(within(dialog).getByLabelText('Ends on (optional)'), '2030-05-01')
    expect(within(dialog).getByText("The end date can't be before the start date.")).toBeTruthy()
    expect(server.calls('POST /api/v1/circles/5/recurring')).toHaveLength(0)
  })

  it('shows the server reason for a start date under the date field', async () => {
    fakeServer({
      ...circlePage,
      'POST /api/v1/circles/5/recurring': () =>
        problem(400, 'VALIDATION_FAILED', 'Some fields need attention.', [{ field: 'startDate', message: 'A repeating expense starts today or later.' }]),
    })
    renderApp('/circles/5/recurring')

    await userEvent.click(await screen.findByRole('button', { name: 'Add repeating expense' }))
    const dialog = screen.getByRole('dialog', { name: 'Add repeating expense' })
    await userEvent.type(within(dialog).getByLabelText('What was it for?'), 'Rent')
    await userEvent.type(within(dialog).getByLabelText('Amount'), '30000')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Add repeating expense' }))

    const field = within(dialog).getByLabelText('Starts on')
    await waitFor(() => expect(field.getAttribute('aria-invalid')).toBe('true'))
    expect(within(dialog).getByText('A repeating expense starts today or later.')).toBeTruthy()
  })

  it('offers no Repeat control when editing an ordinary expense, and says when an expense came from a repeating one', async () => {
    const rent: Expense = {
      id: 88, circleId: 5, circleName: 'Flat 4B', description: 'Rent', amountMinor: 3000000, paidBy: { id: 30, displayName: 'Asha Rao' },
      category: 'HOME', expenseDate: '2026-11-01', note: 'x', splitType: 'EQUAL', recurringId: 3,
      splits: [
        { memberId: 30, displayName: 'Asha Rao', shareMinor: 1000000, splitValue: null },
        { memberId: 31, displayName: 'Rohit', shareMinor: 1000000, splitValue: null },
        { memberId: 32, displayName: 'Meera', shareMinor: 1000000, splitValue: null },
      ],
      yourShareMinor: 1000000, yourNetMinor: 2000000, createdBy: { id: 30, displayName: 'Asha Rao' }, canEdit: true, version: 0,
      createdAt: '2026-11-01T00:30:00Z', updatedAt: '2026-11-01T00:30:00Z', deletedAt: null,
    }
    fakeServer({ ...circlePage, 'GET /api/v1/circles/5/expenses': () => pageOf([rent]) })
    renderApp('/circles/5')

    await userEvent.click(await screen.findByRole('button', { name: /Rent/ }))
    const detail = screen.getByRole('dialog', { name: 'Rent' })
    expect(within(detail).getByText(/It was added automatically because it repeats\./)).toBeTruthy()
    await userEvent.click(within(detail).getByRole('button', { name: 'Edit' }))
    const edit = screen.getByRole('dialog', { name: 'Edit expense' })
    expect(within(edit).getByLabelText('Note (optional)')).toBeTruthy()
    expect(within(edit).queryByRole('group', { name: 'Repeat' })).toBeNull()
    expect(within(edit).getByLabelText('Date')).toBeTruthy()
  })
})

describe('the circle page', () => {
  it('links to its repeating expenses and says nothing more when all is well', async () => {
    fakeServer({ ...circlePage, 'GET /api/v1/circles/5/recurring': () => jsonResponse(200, { items: [recurring()] }) })
    renderApp('/circles/5')

    expect((await screen.findByRole('link', { name: 'Repeating expenses' })).getAttribute('href')).toBe('/circles/5/recurring')
    await screen.findByRole('region', { name: 'Balances' })
    expect(screen.queryByText(/has stopped/)).toBeNull()
  })

  it('points out a repeating expense that has stopped because someone left', async () => {
    fakeServer({
      ...circlePage,
      'GET /api/v1/circles/5/recurring': () => jsonResponse(200, { items: [recurring(), recurring({ id: 5, description: 'Cleaner', status: 'PAUSED', needsAttention: true })] }),
    })
    renderApp('/circles/5')

    const notice = await screen.findByText('The repeating expense "Cleaner" has stopped.')
    const link = within(notice.closest('p')!).getByRole('link', { name: 'Review repeating expenses' })
    expect(link.getAttribute('href')).toBe('/circles/5/recurring')
  })

  it('still works when the repeating expenses cannot be loaded', async () => {
    fakeServer({ ...circlePage, 'GET /api/v1/circles/5/recurring': () => problem(500, 'INTERNAL_ERROR', 'Something went wrong on our side.') })
    renderApp('/circles/5')

    expect(await screen.findByRole('heading', { level: 1, name: 'Flat 4B' })).toBeTruthy()
    expect(await screen.findByRole('region', { name: 'Balances' })).toBeTruthy()
    expect(screen.queryByRole('alert')).toBeNull()
  })
})
