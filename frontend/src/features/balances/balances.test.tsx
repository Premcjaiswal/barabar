import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { Switch } from '../../components/Switch'
import { todayIso } from '../../lib/dates'
import { emptyPage, fakeServer, jsonResponse, pageOf, problem, renderApp, session } from '../../test/fakeServer'
import { setAccessToken } from '../auth/session'
import type { CircleDetail, Member } from '../circles/api'
import type { Balances, Debt, Settlement } from './api'
import { paymentSentence, yoursFirst } from './wording'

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

const ASHA = { id: 30, displayName: 'Asha Rao' }
const ROHIT = { id: 31, displayName: 'Rohit' }
const MEERA = { id: 32, displayName: 'Meera' }

/** Asha (the viewer) is an admin. */
const circle: CircleDetail = {
  id: 5,
  name: 'Goa 2026',
  description: null,
  icon: 'sun',
  currency: 'INR',
  simplifyDebts: true,
  memberCount: 3,
  members: [member(30, 'Asha Rao', { isYou: true, role: 'ADMIN' }), member(31, 'Rohit'), member(32, 'Meera', { hasAccount: false })],
  yourNetMinor: 20000,
  yourRole: 'ADMIN',
  yourMemberId: 30,
  version: 4,
}

/** The same circle seen by Rohit, who is not an admin. */
const circleAsRohit: CircleDetail = {
  ...circle,
  members: [member(30, 'Asha Rao', { role: 'ADMIN' }), member(31, 'Rohit', { isYou: true }), member(32, 'Meera', { hasAccount: false })],
  yourRole: 'MEMBER',
  yourMemberId: 31,
}

/** Asha and Rohit are each owed 200.00 by Meera. The server lists Rohit's debt first. */
function balances(overrides: Partial<Balances> = {}, you = 30): Balances {
  const debts: Debt[] = [
    { from: MEERA, to: ROHIT, amountMinor: 20000, involvesYou: you === 31 },
    { from: MEERA, to: ASHA, amountMinor: 20000, involvesYou: you === 30 },
  ]
  return {
    currency: 'INR',
    simplifyDebts: true,
    mode: 'SIMPLIFIED',
    members: [
      { memberId: 30, displayName: 'Asha Rao', netMinor: 20000, active: true },
      { memberId: 31, displayName: 'Rohit', netMinor: 20000, active: true },
      { memberId: 32, displayName: 'Meera', netMinor: -40000, active: true },
    ],
    debts,
    yourNetMinor: 20000,
    ...overrides,
  }
}

const square: Balances = balances({
  members: [
    { memberId: 30, displayName: 'Asha Rao', netMinor: 0, active: true },
    { memberId: 31, displayName: 'Rohit', netMinor: 0, active: true },
    { memberId: 32, displayName: 'Meera', netMinor: 0, active: true },
  ],
  debts: [],
  yourNetMinor: 0,
})

function settlement(overrides: Partial<Settlement> = {}): Settlement {
  return {
    id: 14,
    circleId: 5,
    from: ROHIT,
    to: ASHA,
    amountMinor: 671500,
    settledOn: '2026-11-24',
    note: 'UPI',
    createdBy: ROHIT,
    canDelete: true,
    createdAt: '2026-11-24T10:00:00Z',
    ...overrides,
  }
}

function routes(extra: Record<string, () => Response> = {}) {
  return {
    'POST /api/v1/auth/refresh': () => jsonResponse(200, session()),
    'GET /api/v1/circles/5': () => jsonResponse(200, circle),
    'GET /api/v1/circles/5/expenses': emptyPage,
    'GET /api/v1/circles/5/balances': () => jsonResponse(200, balances()),
    'GET /api/v1/circles/5/settlements': emptyPage,
    ...extra,
  }
}

async function panel() {
  return screen.findByRole('region', { name: 'Balances' })
}

describe('wording', () => {
  it('describes a payment from the viewer’s side', () => {
    expect(paymentSentence(ROHIT, ASHA, 30)).toBe('Rohit pays you')
    expect(paymentSentence(ASHA, ROHIT, 30)).toBe('You pay Rohit')
    expect(paymentSentence(MEERA, ROHIT, 30)).toBe('Meera pays Rohit')
    expect(paymentSentence(ROHIT, ASHA, 30, 'past')).toBe('Rohit paid you')
    expect(paymentSentence(ASHA, ROHIT, 30, 'past')).toBe('You paid Rohit')
    expect(paymentSentence(MEERA, ROHIT, 30, 'past')).toBe('Meera paid Rohit')
  })

  it('puts the viewer’s own debts first and keeps the rest in order', () => {
    const debts: Debt[] = [
      { from: MEERA, to: ROHIT, amountMinor: 3, involvesYou: false },
      { from: MEERA, to: ASHA, amountMinor: 2, involvesYou: true },
      { from: ROHIT, to: MEERA, amountMinor: 1, involvesYou: false },
    ]
    expect(yoursFirst(debts).map((d) => d.amountMinor)).toEqual([2, 3, 1])
  })
})

describe('Switch', () => {
  it('is announced as a switch and reports the new position when pressed', async () => {
    const onChange = vi.fn()
    render(<Switch label="Simplify debts" description="Fewer payments." checked={false} onChange={onChange} />)
    const control = screen.getByRole('switch', { name: 'Simplify debts' })
    expect(control.getAttribute('aria-checked')).toBe('false')
    expect(control.getAttribute('aria-describedby')).toBeTruthy()

    await userEvent.click(control)
    expect(onChange).toHaveBeenCalledWith(true)
  })

  it('cannot be flipped again while a change is being saved', async () => {
    const onChange = vi.fn()
    render(<Switch label="Simplify debts" checked onChange={onChange} busy />)
    await userEvent.click(screen.getByRole('switch'))
    expect(onChange).not.toHaveBeenCalled()
  })
})

describe('balances panel', () => {
  it('says where you stand and who pays whom, with your own debts first', async () => {
    fakeServer(routes())
    renderApp('/circles/5')

    const region = await panel()
    expect(await within(region).findByText("In this circle you're owed")).toBeTruthy()
    expect(within(region).getByText('₹200.00', { selector: 'p' })).toBeTruthy()

    const rows = within(region).getAllByRole('button', { name: /^Settle: / })
    expect(rows.map((r) => r.getAttribute('aria-label'))).toEqual([
      'Settle: Meera pays you ₹200.00',
      'Settle: Meera pays Rohit ₹200.00',
    ])
    // Everyone's position, signed so that colour is not the only signal.
    expect(within(region).getAllByText('+₹200.00')).toHaveLength(2)
    expect(within(region).getByText('−₹400.00')).toBeTruthy()
  })

  it('says what you owe when the balance is against you', async () => {
    fakeServer(
      routes({
        'GET /api/v1/circles/5/balances': () =>
          jsonResponse(200, balances({ yourNetMinor: -671500, debts: [{ from: ASHA, to: ROHIT, amountMinor: 671500, involvesYou: true }] })),
      }),
    )
    renderApp('/circles/5')

    const region = await panel()
    expect(await within(region).findByText('In this circle you owe')).toBeTruthy()
    expect(within(region).getByRole('button', { name: 'Settle: You pay Rohit ₹6,715.00' })).toBeTruthy()
  })

  it('says everyone is square when nothing is owed, and still lets a payment be recorded', async () => {
    fakeServer(routes({ 'GET /api/v1/circles/5/balances': () => jsonResponse(200, square) }))
    renderApp('/circles/5')

    const region = await panel()
    expect(await within(region).findByText("You're all square")).toBeTruthy()
    expect(within(region).getByText('Everyone is square.')).toBeTruthy()
    expect(within(region).queryByText('Where everyone stands')).toBeNull()
    expect(within(region).queryByText('Payments recorded')).toBeNull()
    expect(within(region).getByRole('button', { name: 'Record a payment' })).toBeTruthy()
  })

  it('marks someone who has left but still has a balance', async () => {
    fakeServer(
      routes({
        'GET /api/v1/circles/5/balances': () =>
          jsonResponse(
            200,
            balances({
              members: [
                { memberId: 30, displayName: 'Asha Rao', netMinor: 10000, active: true },
                { memberId: 40, displayName: 'Kabir', netMinor: -10000, active: false },
              ],
              debts: [{ from: { id: 40, displayName: 'Kabir' }, to: ASHA, amountMinor: 10000, involvesYou: true }],
              yourNetMinor: 10000,
            }),
          ),
      }),
    )
    renderApp('/circles/5')

    const region = await panel()
    expect(await within(region).findByText('No longer in the circle')).toBeTruthy()
  })

  it('offers a retry when the balances fail to load', async () => {
    const server = fakeServer(
      routes({ 'GET /api/v1/circles/5/balances': () => problem(500, 'INTERNAL_ERROR', 'Something went wrong on our side.') }),
    )
    renderApp('/circles/5')

    const region = await panel()
    expect(await within(region).findByText("We couldn't load the balances.")).toBeTruthy()
    server.on('GET /api/v1/circles/5/balances', () => jsonResponse(200, balances()))
    await userEvent.click(within(region).getByRole('button', { name: 'Try again' }))
    expect(await within(await panel()).findByText("In this circle you're owed")).toBeTruthy()
  })

  it('is not shown while you are the only person in the circle', async () => {
    const server = fakeServer(
      routes({ 'GET /api/v1/circles/5': () => jsonResponse(200, { ...circle, members: [circle.members[0]], memberCount: 1 }) }),
    )
    renderApp('/circles/5')

    expect(await screen.findByText("It's just you so far")).toBeTruthy()
    expect(screen.queryByRole('region', { name: 'Balances' })).toBeNull()
    expect(server.calls('GET /api/v1/circles/5/balances')).toHaveLength(0)
  })
})

describe('simplify debts', () => {
  it('lets an admin switch it off, sending the version it loaded, then reloads the balances', async () => {
    const server = fakeServer(
      routes({ 'PATCH /api/v1/circles/5': () => jsonResponse(200, { ...circle, simplifyDebts: false, version: 5 }) }),
    )
    renderApp('/circles/5')

    const control = await screen.findByRole('switch', { name: 'Simplify debts' })
    expect(control.getAttribute('aria-checked')).toBe('true')
    server.on('GET /api/v1/circles/5/balances', () => jsonResponse(200, balances({ simplifyDebts: false, mode: 'PAIRWISE' })))
    await userEvent.click(control)

    expect(await screen.findByText('Debts are now shown pair by pair')).toBeTruthy()
    expect(server.calls('PATCH /api/v1/circles/5')[0].body).toEqual({ simplifyDebts: false, version: 4 })
    await waitFor(() => expect(screen.getByRole('switch', { name: 'Simplify debts' }).getAttribute('aria-checked')).toBe('false'))
    expect(screen.getByText(/each debt is shown between the two people/i)).toBeTruthy()
  })

  it('shows the reason when the change is refused', async () => {
    fakeServer(
      routes({
        'PATCH /api/v1/circles/5': () =>
          problem(409, 'CONFLICT_STALE_VERSION', 'This circle was changed by someone else. Reload and try again.'),
      }),
    )
    renderApp('/circles/5')

    await userEvent.click(await screen.findByRole('switch', { name: 'Simplify debts' }))
    expect(await screen.findByText('This circle was changed by someone else. Reload and try again.')).toBeTruthy()
    expect(screen.getByRole('switch', { name: 'Simplify debts' }).getAttribute('aria-checked')).toBe('true')
  })

  it('tells a member the setting without offering a switch', async () => {
    fakeServer(
      routes({
        'GET /api/v1/circles/5': () => jsonResponse(200, circleAsRohit),
        'GET /api/v1/circles/5/balances': () => jsonResponse(200, balances({}, 31)),
      }),
    )
    renderApp('/circles/5')

    const region = await panel()
    expect(await within(region).findByText('Simplify debts is on.')).toBeTruthy()
    expect(within(region).getByText(/An admin can change this/)).toBeTruthy()
    expect(screen.queryByRole('switch')).toBeNull()
  })
})

describe('settling up', () => {
  it('records the payment whose row was pressed, prefilled, and reloads the balances', async () => {
    const server = fakeServer(
      routes({ 'POST /api/v1/circles/5/settlements': () => jsonResponse(201, settlement({ from: MEERA, to: ASHA, amountMinor: 20000 })) }),
    )
    renderApp('/circles/5')

    await userEvent.click(await screen.findByRole('button', { name: 'Settle: Meera pays you ₹200.00' }))
    const dialog = screen.getByRole('dialog', { name: 'Settle up' })
    expect(within(dialog).getByText('This records a payment. It does not move money.')).toBeTruthy()
    const amount = within(dialog).getByLabelText('Amount') as HTMLInputElement
    expect(amount.value).toBe('200.00')
    expect((within(dialog).getByRole('radio', { name: /Meera pays you/ }) as HTMLInputElement).checked).toBe(true)
    expect(within(dialog).getByText('Settles this debt in full.')).toBeTruthy()

    server.on('GET /api/v1/circles/5/balances', () => jsonResponse(200, square))
    await userEvent.type(within(dialog).getByLabelText('Note (optional)'), ' UPI ')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Record payment' }))

    expect(await screen.findByText('Payment recorded')).toBeTruthy()
    const call = server.calls('POST /api/v1/circles/5/settlements')[0]
    expect(call.body).toEqual({ fromMemberId: 32, toMemberId: 30, amountMinor: 20000, settledOn: todayIso(), note: 'UPI' })
    expect(call.headers['Idempotency-Key']).toMatch(/^[0-9a-f-]{36}$/)
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
    expect(await screen.findByText('Everyone is square.')).toBeTruthy()
  })

  it('opens on your own payment from the Settle up button and follows the row you choose', async () => {
    fakeServer(routes())
    renderApp('/circles/5')

    await userEvent.click(await screen.findByRole('button', { name: 'Settle up' }))
    const dialog = screen.getByRole('dialog', { name: 'Settle up' })
    // An admin is offered every payment; their own comes first and is chosen.
    const options = within(dialog).getAllByRole('radio')
    expect(options).toHaveLength(3)
    expect((options[0] as HTMLInputElement).checked).toBe(true)

    await userEvent.clear(within(dialog).getByLabelText('Amount'))
    await userEvent.type(within(dialog).getByLabelText('Amount'), '50')
    expect(within(dialog).getByText('Leaves ₹150.00 still to pay.')).toBeTruthy()

    await userEvent.click(within(dialog).getByRole('radio', { name: /Meera pays Rohit/ }))
    expect((within(dialog).getByLabelText('Amount') as HTMLInputElement).value).toBe('200.00')
  })

  it('warns, without blocking, when the amount is more than is owed', async () => {
    const server = fakeServer(
      routes({ 'POST /api/v1/circles/5/settlements': () => jsonResponse(201, settlement()) }),
    )
    renderApp('/circles/5')

    await userEvent.click(await screen.findByRole('button', { name: 'Settle: Meera pays you ₹200.00' }))
    const dialog = screen.getByRole('dialog', { name: 'Settle up' })
    await userEvent.clear(within(dialog).getByLabelText('Amount'))
    await userEvent.type(within(dialog).getByLabelText('Amount'), '250')
    expect(within(dialog).getByText('That is ₹50.00 more than the ₹200.00 owed. The extra will show as owed back.')).toBeTruthy()

    await userEvent.click(within(dialog).getByRole('button', { name: 'Record payment' }))
    await waitFor(() => expect(server.calls('POST /api/v1/circles/5/settlements')).toHaveLength(1))
    expect(server.calls('POST /api/v1/circles/5/settlements')[0].body).toMatchObject({ amountMinor: 25000 })
  })

  it('lets an admin record a different payment between any two people', async () => {
    const server = fakeServer(
      routes({ 'POST /api/v1/circles/5/settlements': () => jsonResponse(201, settlement()) }),
    )
    renderApp('/circles/5')

    await userEvent.click(await screen.findByRole('button', { name: 'Settle up' }))
    const dialog = screen.getByRole('dialog', { name: 'Settle up' })
    await userEvent.click(within(dialog).getByRole('radio', { name: 'A different payment' }))

    const payer = within(dialog).getByRole('group', { name: 'Who paid?' })
    const receiver = within(dialog).getByRole('group', { name: 'Who was paid?' })
    await userEvent.click(within(payer).getByRole('radio', { name: 'Rohit' }))
    // The payer cannot also be the receiver.
    expect(within(receiver).queryByRole('radio', { name: 'Rohit' })).toBeNull()
    await userEvent.click(within(receiver).getByRole('radio', { name: 'Meera' }))

    await userEvent.clear(within(dialog).getByLabelText('Amount'))
    await userEvent.type(within(dialog).getByLabelText('Amount'), '75.5')
    expect(
      within(dialog).getByText('Nothing is owed in this direction right now, so the whole amount will show as owed back.'),
    ).toBeTruthy()
    await userEvent.click(within(dialog).getByRole('button', { name: 'Record payment' }))

    await waitFor(() => expect(server.calls('POST /api/v1/circles/5/settlements')).toHaveLength(1))
    expect(server.calls('POST /api/v1/circles/5/settlements')[0].body).toEqual({
      fromMemberId: 31,
      toMemberId: 32,
      amountMinor: 7550,
      settledOn: todayIso(),
      note: null,
    })
  })

  it('offers a member only the payments they made or received', async () => {
    fakeServer(
      routes({
        'GET /api/v1/circles/5': () => jsonResponse(200, circleAsRohit),
        'GET /api/v1/circles/5/balances': () => jsonResponse(200, balances({}, 31)),
      }),
    )
    renderApp('/circles/5')

    const region = await panel()
    // Meera's debt to Asha is shown, but Rohit cannot record it, so it is not a button.
    expect(await within(region).findByText('Meera pays Asha Rao')).toBeTruthy()
    expect(within(region).getAllByRole('button', { name: /^Settle: / })).toHaveLength(1)

    await userEvent.click(within(region).getByRole('button', { name: 'Settle up' }))
    const dialog = screen.getByRole('dialog', { name: 'Settle up' })
    expect(within(dialog).getByRole('radio', { name: /Meera pays you/ })).toBeTruthy()
    expect(within(dialog).queryByRole('radio', { name: /Meera pays Asha Rao/ })).toBeNull()

    await userEvent.click(within(dialog).getByRole('radio', { name: 'A different payment' }))
    const payer = within(dialog).getByRole('group', { name: 'Who paid?' })
    const receiver = within(dialog).getByRole('group', { name: 'Who was paid?' })
    // When someone else paid, the only person they can have paid is you.
    await userEvent.click(within(payer).getByRole('radio', { name: 'Asha Rao' }))
    expect(within(receiver).getAllByRole('radio').map((r) => r.parentElement?.textContent)).toEqual(['You'])
    // When you paid, it can be anyone else.
    await userEvent.click(within(payer).getByRole('radio', { name: 'You' }))
    expect(within(receiver).getAllByRole('radio').map((r) => r.parentElement?.textContent)).toEqual(['Asha Rao', 'Meera'])
    expect(within(dialog).getByText(/An admin can record one between two other people/)).toBeTruthy()
  })

  it('will not send without an amount', async () => {
    const server = fakeServer(routes({ 'GET /api/v1/circles/5/balances': () => jsonResponse(200, square) }))
    renderApp('/circles/5')

    await userEvent.click(await screen.findByRole('button', { name: 'Record a payment' }))
    const dialog = screen.getByRole('dialog', { name: 'Settle up' })
    // Nothing is suggested, so the form goes straight to choosing the two people.
    expect(within(dialog).queryByText('Which payment?')).toBeNull()
    expect(within(dialog).getByRole('group', { name: 'Who paid?' })).toBeTruthy()

    await userEvent.click(within(dialog).getByRole('button', { name: 'Record payment' }))
    expect(within(dialog).getByText('Enter an amount above ₹0.')).toBeTruthy()
    expect(server.calls('POST /api/v1/circles/5/settlements')).toHaveLength(0)
  })

  it('shows the server reason under the right field and retries with the same key', async () => {
    const server = fakeServer(
      routes({
        'POST /api/v1/circles/5/settlements': () =>
          problem(400, 'VALIDATION_FAILED', 'Some fields need attention.', [{ field: 'settledOn', message: "The date can't be in the future." }]),
      }),
    )
    renderApp('/circles/5')

    await userEvent.click(await screen.findByRole('button', { name: 'Settle: Meera pays you ₹200.00' }))
    const dialog = screen.getByRole('dialog', { name: 'Settle up' })
    await userEvent.click(within(dialog).getByRole('button', { name: 'Record payment' }))
    expect(await within(dialog).findByText("The date can't be in the future.")).toBeTruthy()

    server.on('POST /api/v1/circles/5/settlements', () => problem(500, 'INTERNAL_ERROR', 'Something went wrong on our side.'))
    await userEvent.click(within(dialog).getByRole('button', { name: 'Record payment' }))
    expect(await within(dialog).findByText('Something went wrong on our side.')).toBeTruthy()

    const calls = server.calls('POST /api/v1/circles/5/settlements')
    expect(calls).toHaveLength(2)
    expect(calls[1].headers['Idempotency-Key']).toBe(calls[0].headers['Idempotency-Key'])
  })
})

describe('payments recorded', () => {
  it('lists them from the viewer’s side with the date and note', async () => {
    fakeServer(
      routes({
        'GET /api/v1/circles/5/settlements': () =>
          pageOf([settlement(), settlement({ id: 15, from: MEERA, to: ROHIT, amountMinor: 5000, note: null, canDelete: false })]),
      }),
    )
    renderApp('/circles/5')

    const region = await panel()
    expect(await within(region).findByText('Rohit paid you')).toBeTruthy()
    expect(within(region).getByText('24 Nov 2026 · UPI')).toBeTruthy()
    expect(within(region).getByText('Meera paid Rohit')).toBeTruthy()
    // Only a payment you may delete has a delete button.
    expect(within(region).getAllByRole('button', { name: /^Delete payment: / })).toHaveLength(1)
  })

  it('asks before deleting, then offers an undo that restores it', async () => {
    const server = fakeServer(
      routes({
        'GET /api/v1/circles/5/settlements': () => pageOf([settlement()]),
        'DELETE /api/v1/circles/5/settlements/14': () => jsonResponse(204),
        'POST /api/v1/circles/5/settlements/14/restore': () => jsonResponse(200, settlement()),
      }),
    )
    renderApp('/circles/5')

    await userEvent.click(await screen.findByRole('button', { name: 'Delete payment: Rohit paid you ₹6,715.00' }))
    const confirm = screen.getByRole('dialog', { name: 'Delete this payment?' })
    expect(within(confirm).getByText(/Rohit paid you ₹6,715\.00 on 24 Nov 2026/)).toBeTruthy()
    expect(server.calls('DELETE /api/v1/circles/5/settlements/14')).toHaveLength(0)

    server.on('GET /api/v1/circles/5/settlements', emptyPage)
    await userEvent.click(within(confirm).getByRole('button', { name: 'Delete payment' }))
    expect(await screen.findByText('Payment deleted')).toBeTruthy()
    expect(server.calls('DELETE /api/v1/circles/5/settlements/14')).toHaveLength(1)
    await waitFor(() => expect(screen.queryByText('Rohit paid you')).toBeNull())

    server.on('GET /api/v1/circles/5/settlements', () => pageOf([settlement()]))
    await userEvent.click(screen.getByRole('button', { name: 'Undo' }))
    expect(await screen.findByText('Payment restored')).toBeTruthy()
    expect(server.calls('POST /api/v1/circles/5/settlements/14/restore')).toHaveLength(1)
    expect(await screen.findByText('Rohit paid you')).toBeTruthy()
  })

  it('loads further pages on request', async () => {
    const first = Array.from({ length: 10 }, (_, i) => settlement({ id: 100 + i, note: `Payment ${i + 1}` }))
    const server = fakeServer(
      routes({
        'GET /api/v1/circles/5/settlements': () =>
          jsonResponse(200, { items: first, page: 0, size: 10, totalItems: 11, totalPages: 2 }),
      }),
    )
    renderApp('/circles/5')

    const more = await screen.findByRole('button', { name: 'Load more (1 left)' })
    server.on('GET /api/v1/circles/5/settlements', () =>
      jsonResponse(200, { items: [settlement({ id: 200, note: 'Payment 11' })], page: 1, size: 10, totalItems: 11, totalPages: 2 }),
    )
    await userEvent.click(more)

    expect(await screen.findByText('24 Nov 2026 · Payment 11')).toBeTruthy()
    expect(server.calls('GET /api/v1/circles/5/settlements').at(-1)?.query).toMatchObject({ page: '1', size: '10' })
    expect(screen.queryByRole('button', { name: /Load more/ })).toBeNull()
  })
})
