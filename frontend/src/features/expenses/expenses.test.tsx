import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { emptyPage, fakeServer, jsonResponse, pageOf, problem, renderApp, session, squareBalances } from '../../test/fakeServer'
import { setAccessToken } from '../auth/session'
import type { CircleDetail, Member } from '../circles/api'
import type { Expense } from './api'
import { formatHundredths, previewSplit } from './splitForm'

afterEach(() => {
  vi.unstubAllGlobals()
  setAccessToken(null)
})

function member(id: number, displayName: string, extra: Partial<Member> = {}): Member {
  return {
    id,
    displayName,
    role: 'MEMBER',
    status: 'ACTIVE',
    hasAccount: true,
    accountDeleted: false,
    isYou: false,
    invitePending: false,
    joinedAt: '2026-11-25T10:00:00Z',
    ...extra,
  }
}

const circle: CircleDetail = {
  id: 5,
  name: 'Goa 2026',
  description: null,
  icon: 'sun',
  currency: 'INR',
  simplifyDebts: true,
  memberCount: 3,
  members: [member(30, 'Asha Rao', { isYou: true, role: 'ADMIN' }), member(31, 'Rohit'), member(32, 'Meera', { hasAccount: false })],
  yourNetMinor: 0,
  yourRole: 'ADMIN',
  yourMemberId: 30,
  version: 0,
}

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

const base = {
  'POST /api/v1/auth/refresh': () => jsonResponse(200, session()),
  'GET /api/v1/circles/5': () => jsonResponse(200, circle),
  // The page also shows balances; these tests are about expenses.
  'GET /api/v1/circles/5/balances': squareBalances,
  'GET /api/v1/circles/5/settlements': emptyPage,
}

async function openAddDialog() {
  await userEvent.click(await within(await screen.findByRole('main')).findByRole('button', { name: 'Add expense' }))
  return screen.getByRole('dialog', { name: 'Add expense' })
}

describe('previewSplit (the form logic)', () => {
  const everyone = [30, 31, 32]

  it('previews an equal split to the paisa', () => {
    const preview = previewSplit(10000, { type: 'EQUAL', included: everyone, entries: {} })
    expect(preview.valid).toBe(true)
    expect(preview.shares).toEqual({ 30: 3334, 31: 3333, 32: 3333 })
  })

  it('says how much is left to assign, or how far over, for exact amounts', () => {
    const left = previewSplit(100000, { type: 'EXACT', included: everyone, entries: { 30: '600', 31: '280' } })
    expect(left).toMatchObject({ valid: false, problem: true, status: '₹120.00 left to assign' })

    const over = previewSplit(100000, { type: 'EXACT', included: everyone, entries: { 30: '600', 31: '280', 32: '150.50' } })
    expect(over.status).toBe('Over by ₹30.50')

    const exact = previewSplit(100000, { type: 'EXACT', included: everyone, entries: { 30: '600', 31: '280', 32: '120' } })
    expect(exact.valid).toBe(true)
    expect(exact.shares).toEqual({ 30: 60000, 31: 28000, 32: 12000 })
  })

  it('does the same for percentages, which are read as basis points', () => {
    const left = previewSplit(10001, { type: 'PERCENT', included: everyone, entries: { 30: '50', 31: '30' } })
    expect(left.status).toBe('20% left to assign')
    const over = previewSplit(10001, { type: 'PERCENT', included: everyone, entries: { 30: '50', 31: '30', 32: '25.5' } })
    expect(over.status).toBe('Over by 5.5%')

    const done = previewSplit(10001, { type: 'PERCENT', included: everyone, entries: { 30: '50', 31: '30', 32: '20' } })
    expect(done.valid).toBe(true)
    expect(done.participants).toEqual([
      { memberId: 30, value: 5000 },
      { memberId: 31, value: 3000 },
      { memberId: 32, value: 2000 },
    ])
    expect(done.shares).toEqual({ 30: 5001, 31: 3000, 32: 2000 })
  })

  it('reads shares as hundredths and needs a number for everyone', () => {
    const ok = previewSplit(10000, { type: 'SHARES', included: [30, 31], entries: { 30: '1.5', 31: '1' } })
    expect(ok.participants).toEqual([{ memberId: 30, value: 150 }, { memberId: 31, value: 100 }])
    expect(ok.shares).toEqual({ 30: 6000, 31: 4000 })

    const missing = previewSplit(10000, { type: 'SHARES', included: [30, 31], entries: { 30: '1' } })
    expect(missing).toMatchObject({ valid: false, status: 'Enter a number of shares for each person.' })
  })

  it('needs at least one person, and waits quietly for an amount', () => {
    expect(previewSplit(10000, { type: 'EQUAL', included: [], entries: {} }).status).toBe(
      'Choose at least one person to split with.',
    )
    expect(previewSplit(null, { type: 'EQUAL', included: everyone, entries: {} })).toMatchObject({
      valid: false,
      problem: false,
      status: null,
    })
  })

  it('formats percentages and share counts without trailing zeros', () => {
    expect(formatHundredths(5000)).toBe('50')
    expect(formatHundredths(1250)).toBe('12.5')
    expect(formatHundredths(3333)).toBe('33.33')
    expect(formatHundredths(100)).toBe('1')
  })
})

describe('expense list', () => {
  it('invites the first expense when there are none', async () => {
    fakeServer({ ...base, 'GET /api/v1/circles/5/expenses': emptyPage })
    renderApp('/circles/5')
    expect(await screen.findByRole('heading', { name: 'Nothing to split yet' })).toBeTruthy()
  })

  it('shows who paid and what each expense meant for you', async () => {
    fakeServer({
      ...base,
      'GET /api/v1/circles/5/expenses': () =>
        pageOf([
          expense(),
          expense({ id: 89, description: 'Cab', paidBy: { id: 31, displayName: 'Rohit' }, amountMinor: 90000, yourNetMinor: -30000, yourShareMinor: 30000 }),
          expense({ id: 90, description: 'Their thing', paidBy: { id: 31, displayName: 'Rohit' }, yourNetMinor: 0, yourShareMinor: 0 }),
        ]),
    })
    renderApp('/circles/5')

    const dinner = await screen.findByRole('button', { name: /Dinner at the shack/ })
    expect(dinner.textContent).toContain('You paid ₹4,800.00')
    expect(dinner.textContent).toContain('you lent ₹3,200.00')
    const cab = screen.getByRole('button', { name: /Cab/ })
    expect(cab.textContent).toContain('Rohit paid ₹900.00')
    expect(cab.textContent).toContain('you borrowed ₹300.00')
    expect(screen.getByRole('button', { name: /Their thing/ }).textContent).toContain('not involved')
    expect(screen.getByRole('heading', { name: '20 Nov 2026' })).toBeTruthy()
  })

  it('asks for deleted expenses only when the box is ticked, and can restore one', async () => {
    const server = fakeServer({
      ...base,
      'GET /api/v1/circles/5/expenses': (request) =>
        request.query.includeDeleted === 'true'
          ? pageOf([expense({ deletedAt: '2026-11-21T10:00:00Z' })])
          : pageOf([expense({ id: 89, description: 'Cab' })]),
      'POST /api/v1/circles/5/expenses/88/restore': () => jsonResponse(200, expense()),
    })
    renderApp('/circles/5')
    await screen.findByRole('button', { name: /Cab/ })
    expect(screen.queryByText('Dinner at the shack')).toBeNull()

    await userEvent.click(screen.getByRole('checkbox', { name: 'Show deleted expenses' }))
    await userEvent.click(await screen.findByRole('button', { name: 'Restore Dinner at the shack' }))

    expect(await screen.findByText('Expense restored')).toBeTruthy()
    expect(server.calls('POST /api/v1/circles/5/expenses/88/restore')).toHaveLength(1)
  })

  it('loads further pages on request', async () => {
    const server = fakeServer({
      ...base,
      'GET /api/v1/circles/5/expenses': (request) =>
        jsonResponse(200, {
          items: [expense({ id: request.query.page === '0' ? 1 : 2, description: request.query.page === '0' ? 'First page' : 'Second page' })],
          page: Number(request.query.page),
          size: 20,
          totalItems: 2,
          totalPages: 2,
        }),
    })
    renderApp('/circles/5')
    await screen.findByRole('button', { name: /First page/ })

    await userEvent.click(screen.getByRole('button', { name: 'Load more (1 left)' }))
    expect(await screen.findByRole('button', { name: /Second page/ })).toBeTruthy()
    expect(screen.queryByRole('button', { name: /Load more/ })).toBeNull()
    expect(server.calls('GET /api/v1/circles/5/expenses').map((c) => c.query.page)).toEqual(['0', '1'])
  })
})

describe('adding an expense', () => {
  it('needs only a description and an amount for an equal split among everyone', async () => {
    const server = fakeServer({
      ...base,
      'GET /api/v1/circles/5/expenses': emptyPage,
      'POST /api/v1/circles/5/expenses': () => jsonResponse(201, expense()),
    })
    renderApp('/circles/5')
    const dialog = await openAddDialog()

    await userEvent.type(within(dialog).getByLabelText('What was it for?'), 'Dinner at the shack')
    await userEvent.type(within(dialog).getByLabelText('Amount'), '4800')
    expect(within(dialog).getByText(/Split equally among everyone, about ₹1,600.00 each/)).toBeTruthy()
    await userEvent.click(within(dialog).getByRole('button', { name: 'Add expense' }))

    expect(await screen.findByText('Expense added')).toBeTruthy()
    const call = server.calls('POST /api/v1/circles/5/expenses')[0]
    expect(call.body).toMatchObject({
      description: 'Dinner at the shack',
      amountMinor: 480000,
      paidByMemberId: 30,
      category: 'FOOD',
      note: null,
      splitType: 'EQUAL',
      participants: [
        { memberId: 30, value: null },
        { memberId: 31, value: null },
        { memberId: 32, value: null },
      ],
    })
    // The amount travels as whole paise, and no share is ever sent: the server computes them.
    expect(JSON.stringify(call.body)).not.toContain('shareMinor')
    expect(call.headers['Idempotency-Key']).toMatch(/^[0-9a-f]{8}-[0-9a-f]{4}-/)
  })

  it('will not submit without a description and an amount', async () => {
    const server = fakeServer({ ...base, 'GET /api/v1/circles/5/expenses': emptyPage })
    renderApp('/circles/5')
    const dialog = await openAddDialog()
    await userEvent.click(within(dialog).getByRole('button', { name: 'Add expense' }))

    expect(await within(dialog).findByText('Say what it was for.')).toBeTruthy()
    expect(within(dialog).getByText('Enter an amount above ₹0.')).toBeTruthy()
    expect(server.calls('POST /api/v1/circles/5/expenses')).toHaveLength(0)
  })

  it('splits by percentage with a live preview, and blocks saving until it adds up', async () => {
    const server = fakeServer({
      ...base,
      'GET /api/v1/circles/5/expenses': emptyPage,
      'POST /api/v1/circles/5/expenses': () => jsonResponse(201, expense()),
    })
    renderApp('/circles/5')
    const dialog = await openAddDialog()
    await userEvent.type(within(dialog).getByLabelText('What was it for?'), 'Cab')
    await userEvent.type(within(dialog).getByLabelText('Amount'), '100.01')
    await userEvent.click(within(dialog).getByRole('button', { name: 'More options' }))
    await userEvent.click(within(dialog).getByRole('radio', { name: 'Percentages' }))

    await userEvent.type(within(dialog).getByLabelText('Your percentage'), '50')
    await userEvent.type(within(dialog).getByLabelText("Rohit's percentage"), '30')
    expect(within(dialog).getByText('20% left to assign')).toBeTruthy()
    await userEvent.click(within(dialog).getByRole('button', { name: 'Add expense' }))
    expect(server.calls('POST /api/v1/circles/5/expenses')).toHaveLength(0)

    await userEvent.type(within(dialog).getByLabelText("Meera's percentage"), '20')
    expect(within(dialog).getByText('The shares add up to the total.')).toBeTruthy()
    // The leftover paisa of ₹100.01 goes to the largest fraction, exactly as on the server.
    const shares = within(dialog).getAllByText('Share:').map((s) => s.parentElement?.textContent?.replace('Share: ', ''))
    expect(shares).toEqual(['₹50.01', '₹30.00', '₹20.00'])

    await userEvent.click(within(dialog).getByRole('button', { name: 'Add expense' }))
    await waitFor(() => expect(server.calls('POST /api/v1/circles/5/expenses')).toHaveLength(1))
    expect(server.calls('POST /api/v1/circles/5/expenses')[0].body).toMatchObject({
      amountMinor: 10001,
      splitType: 'PERCENT',
      participants: [
        { memberId: 30, value: 5000 },
        { memberId: 31, value: 3000 },
        { memberId: 32, value: 2000 },
      ],
    })
  })

  it('splits by exact amounts among only the people ticked, with a different payer', async () => {
    const server = fakeServer({
      ...base,
      'GET /api/v1/circles/5/expenses': emptyPage,
      'POST /api/v1/circles/5/expenses': () => jsonResponse(201, expense()),
    })
    renderApp('/circles/5')
    const dialog = await openAddDialog()
    await userEvent.type(within(dialog).getByLabelText('What was it for?'), 'Groceries')
    await userEvent.type(within(dialog).getByLabelText('Amount'), '1000')
    await userEvent.click(within(dialog).getByRole('radio', { name: 'Rohit' }))
    await userEvent.click(within(dialog).getByRole('button', { name: 'More options' }))
    await userEvent.click(within(dialog).getByRole('radio', { name: 'Exact amounts' }))
    await userEvent.click(within(dialog).getByRole('checkbox', { name: 'Meera' }))

    await userEvent.type(within(dialog).getByLabelText('Your amount'), '600')
    expect(within(dialog).getByText('₹400.00 left to assign')).toBeTruthy()
    await userEvent.type(within(dialog).getByLabelText("Rohit's amount"), '400')
    await userEvent.click(within(dialog).getByRole('radio', { name: 'Shopping' }))
    await userEvent.type(within(dialog).getByLabelText('Note (optional)'), 'Big shop')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Add expense' }))

    await waitFor(() => expect(server.calls('POST /api/v1/circles/5/expenses')).toHaveLength(1))
    expect(server.calls('POST /api/v1/circles/5/expenses')[0].body).toMatchObject({
      paidByMemberId: 31,
      category: 'SHOPPING',
      note: 'Big shop',
      splitType: 'EXACT',
      participants: [
        { memberId: 30, value: 60000 },
        { memberId: 31, value: 40000 },
      ],
    })
  })

  it('splits by shares, starting everyone at one share', async () => {
    const server = fakeServer({
      ...base,
      'GET /api/v1/circles/5/expenses': emptyPage,
      'POST /api/v1/circles/5/expenses': () => jsonResponse(201, expense()),
    })
    renderApp('/circles/5')
    const dialog = await openAddDialog()
    await userEvent.type(within(dialog).getByLabelText('What was it for?'), 'Villa')
    await userEvent.type(within(dialog).getByLabelText('Amount'), '100')
    await userEvent.click(within(dialog).getByRole('button', { name: 'More options' }))
    await userEvent.click(within(dialog).getByRole('radio', { name: 'Shares' }))

    const yours = within(dialog).getByLabelText('Your shares') as HTMLInputElement
    expect(yours.value).toBe('1')
    await userEvent.clear(yours)
    await userEvent.type(yours, '2')
    expect(within(dialog).getAllByText('Share:').map((s) => s.parentElement?.textContent?.replace('Share: ', ''))).toEqual(['₹50.00', '₹25.00', '₹25.00'])

    await userEvent.click(within(dialog).getByRole('button', { name: 'Add expense' }))
    await waitFor(() => expect(server.calls('POST /api/v1/circles/5/expenses')).toHaveLength(1))
    expect(server.calls('POST /api/v1/circles/5/expenses')[0].body).toMatchObject({
      splitType: 'SHARES',
      participants: [
        { memberId: 30, value: 200 },
        { memberId: 31, value: 100 },
        { memberId: 32, value: 100 },
      ],
    })
  })

  it('sends the same idempotency key when a failed save is retried', async () => {
    let attempts = 0
    const server = fakeServer({
      ...base,
      'GET /api/v1/circles/5/expenses': emptyPage,
      'POST /api/v1/circles/5/expenses': () =>
        ++attempts === 1 ? problem(500, 'INTERNAL_ERROR', 'Something went wrong on our side. Please try again.') : jsonResponse(201, expense()),
    })
    renderApp('/circles/5')
    const dialog = await openAddDialog()
    await userEvent.type(within(dialog).getByLabelText('What was it for?'), 'Dinner')
    await userEvent.type(within(dialog).getByLabelText('Amount'), '100')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Add expense' }))
    expect((await within(dialog).findByRole('alert')).textContent).toContain('Something went wrong on our side.')

    await userEvent.click(within(dialog).getByRole('button', { name: 'Add expense' }))
    expect(await screen.findByText('Expense added')).toBeTruthy()
    const keys = server.calls('POST /api/v1/circles/5/expenses').map((c) => c.headers['Idempotency-Key'])
    expect(keys).toHaveLength(2)
    expect(keys[0]).toBe(keys[1])
  })

  it('shows the server reason under the right field', async () => {
    fakeServer({
      ...base,
      'GET /api/v1/circles/5/expenses': emptyPage,
      'POST /api/v1/circles/5/expenses': () =>
        problem(400, 'VALIDATION_FAILED', 'One or more fields are invalid.', [
          { field: 'expenseDate', message: "The date can't be in the future." },
        ]),
    })
    renderApp('/circles/5')
    const dialog = await openAddDialog()
    await userEvent.type(within(dialog).getByLabelText('What was it for?'), 'Dinner')
    await userEvent.type(within(dialog).getByLabelText('Amount'), '100')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Add expense' }))
    expect(await within(dialog).findByText("The date can't be in the future.")).toBeTruthy()
  })
})

describe('viewing, editing and deleting', () => {
  const listed = { ...base, 'GET /api/v1/circles/5/expenses': () => pageOf([expense({ note: 'Includes dessert' })]) }

  it('shows the full breakdown', async () => {
    fakeServer(listed)
    renderApp('/circles/5')
    await userEvent.click(await screen.findByRole('button', { name: /Dinner at the shack/ }))

    const dialog = screen.getByRole('dialog', { name: 'Dinner at the shack' })
    expect(dialog.textContent).toContain('20 Nov 2026 · Food & drinks')
    expect(dialog.textContent).toContain('₹4,800.00')
    expect(dialog.textContent).toContain('You paid · Split equally')
    expect(dialog.textContent).toContain('Includes dessert')
    expect(dialog.textContent).toContain('Added by you on 20 Nov 2026')
    expect(within(dialog).getAllByText('₹1,600.00')).toHaveLength(3)
  })

  it('offers no edit or delete to someone who may not change it', async () => {
    fakeServer({ ...base, 'GET /api/v1/circles/5/expenses': () => pageOf([expense({ canEdit: false, createdBy: { id: 31, displayName: 'Rohit' } })]) })
    renderApp('/circles/5')
    await userEvent.click(await screen.findByRole('button', { name: /Dinner at the shack/ }))

    const dialog = screen.getByRole('dialog', { name: 'Dinner at the shack' })
    expect(within(dialog).queryByRole('button', { name: 'Edit' })).toBeNull()
    expect(within(dialog).queryByRole('button', { name: 'Delete' })).toBeNull()
    expect(dialog.textContent).toContain('Only the person who added it or an admin can change it.')
  })

  it('edits with the form prefilled and sends the version it loaded', async () => {
    const original = expense({
      splitType: 'PERCENT',
      version: 3,
      splits: [
        { memberId: 30, displayName: 'Asha Rao', shareMinor: 240000, splitValue: 5000 },
        { memberId: 31, displayName: 'Rohit', shareMinor: 240000, splitValue: 5000 },
      ],
    })
    const server = fakeServer({
      ...base,
      'GET /api/v1/circles/5/expenses': () => pageOf([original]),
      'PUT /api/v1/circles/5/expenses/88': () => jsonResponse(200, original),
    })
    renderApp('/circles/5')
    await userEvent.click(await screen.findByRole('button', { name: /Dinner at the shack/ }))
    await userEvent.click(screen.getByRole('button', { name: 'Edit' }))

    const dialog = await screen.findByRole('dialog', { name: 'Edit expense' })
    expect((within(dialog).getByLabelText('Amount') as HTMLInputElement).value).toBe('4,800.00')
    // A non-equal split opens with its options showing and its numbers filled in.
    expect((within(dialog).getByLabelText('Your percentage') as HTMLInputElement).value).toBe('50')
    expect((within(dialog).getByRole('checkbox', { name: 'Meera' }) as HTMLInputElement).checked).toBe(false)

    const description = within(dialog).getByLabelText('What was it for?')
    await userEvent.clear(description)
    await userEvent.type(description, 'Dinner and drinks')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Save changes' }))

    expect(await screen.findByText('Expense saved')).toBeTruthy()
    expect(server.calls('PUT /api/v1/circles/5/expenses/88')[0].body).toMatchObject({
      description: 'Dinner and drinks',
      version: 3,
      splitType: 'PERCENT',
      participants: [
        { memberId: 30, value: 5000 },
        { memberId: 31, value: 5000 },
      ],
    })
  })

  it('explains when someone else changed the expense first, without losing their change', async () => {
    fakeServer({
      ...listed,
      'PUT /api/v1/circles/5/expenses/88': () => problem(409, 'CONFLICT_STALE_VERSION', 'This expense was changed by someone else.'),
    })
    renderApp('/circles/5')
    await userEvent.click(await screen.findByRole('button', { name: /Dinner at the shack/ }))
    await userEvent.click(screen.getByRole('button', { name: 'Edit' }))
    const dialog = await screen.findByRole('dialog', { name: 'Edit expense' })
    await userEvent.click(within(dialog).getByRole('button', { name: 'Save changes' }))

    const stale = await screen.findByRole('dialog', { name: 'This expense was changed by someone else' })
    expect(within(stale).getByRole('button', { name: 'Load the latest version' })).toBeTruthy()
    expect(within(stale).getByRole('button', { name: 'Cancel' })).toBeTruthy()
  })

  it('asks before deleting, then offers an undo that restores it', async () => {
    const server = fakeServer({
      ...listed,
      'DELETE /api/v1/circles/5/expenses/88': () => jsonResponse(204),
      'POST /api/v1/circles/5/expenses/88/restore': () => jsonResponse(200, expense()),
    })
    renderApp('/circles/5')
    await userEvent.click(await screen.findByRole('button', { name: /Dinner at the shack/ }))
    await userEvent.click(screen.getByRole('button', { name: 'Delete' }))

    const confirm = await screen.findByRole('dialog', { name: 'Delete "Dinner at the shack"?' })
    expect(server.calls('DELETE /api/v1/circles/5/expenses/88')).toHaveLength(0)
    await userEvent.click(within(confirm).getByRole('button', { name: 'Delete expense' }))

    expect(await screen.findByText('Expense deleted')).toBeTruthy()
    await userEvent.click(screen.getByRole('button', { name: 'Undo' }))
    await waitFor(() => expect(server.calls('POST /api/v1/circles/5/expenses/88/restore')).toHaveLength(1))
    expect(await screen.findByText('Expense restored')).toBeTruthy()
  })
})
