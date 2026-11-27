import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { netBalances, simplify } from '../../lib/debts'
import type { LedgerExpense, Payment } from '../../lib/debts'
import { formatMoney } from '../../lib/money'
import { fakeServer, jsonResponse, renderApp, session } from '../../test/fakeServer'
import { setAccessToken } from '../auth/session'
import { DEMO_EXPENSES, demoLedger, demoName } from './demoLedger'
import type { DemoExpenseKey, VillaSplit } from './demoLedger'

/** The public pages: the landing page and its example, Privacy and Terms. */

afterEach(() => {
  vi.unstubAllGlobals()
  setAccessToken(null)
})

interface VectorLedger {
  name: string
  expenses: Array<LedgerExpense & { description: string }>
  expectedNet: Array<{ memberId: number; netMinor: number }>
  expectedPayments: Payment[]
}

// The file the backend is run against through its real API (DebtVectorsTest.java).
const demoVectors = (
  JSON.parse(readFileSync(resolve(__dirname, '../../../../backend/src/test/resources/vectors/debt-vectors.json'), 'utf8')) as {
    ledgers: VectorLedger[]
  }
).ledgers.filter((ledger) => ledger.name.startsWith('demo: '))

/** Which state of the example a vector's name describes. */
function stateOf(name: string): { included: Set<DemoExpenseKey>; villaSplit: VillaSplit } {
  const included = new Set<DemoExpenseKey>()
  if (name.includes('villa')) included.add('villa')
  if (name.includes('dinner')) included.add('dinner')
  if (name.includes('train tickets')) included.add('train')
  return { included, villaSplit: name.includes('by shares') ? 'shares' : 'equal' }
}

describe('the example ledger', () => {
  it('has a shared vector for every state it can be in', () => {
    // Three expenses in or out, and two ways to split the villa when it is in: 8 + 4.
    expect(demoVectors).toHaveLength(12)
    expect(new Set(demoVectors.map((v) => JSON.stringify([...stateOf(v.name).included].sort()) + stateOf(v.name).villaSplit)).size).toBe(12)
  })

  it.each(demoVectors)('is exactly the vector "$name", and gives its balances and payments', (vector) => {
    const { included, villaSplit } = stateOf(vector.name)
    const ledger = demoLedger(included, villaSplit)

    // The same expenses, field for field, as the ledger the backend is tested with.
    expect(ledger).toEqual(
      vector.expenses.map(({ paidByMemberId, amountMinor, splitType, participants }) => ({
        paidByMemberId,
        amountMinor,
        splitType,
        participants,
      })),
    )
    expect(vector.expenses.map((e) => e.description)).toEqual(
      DEMO_EXPENSES.filter((e) => included.has(e.key)).map((e) => e.description),
    )
    const net = netBalances(ledger)
    expect(Object.fromEntries(net)).toEqual(Object.fromEntries(vector.expectedNet.map((r) => [r.memberId, r.netMinor])))
    expect(simplify(net)).toEqual(vector.expectedPayments)
  })
})

describe('landing page', () => {
  function vectorFor(name: string): VectorLedger {
    const found = demoVectors.find((v) => v.name === name)
    if (!found) throw new Error(`No vector named ${name}`)
    return found
  }

  /** What the "who pays whom" panel says, as "Kabir pays Asha ₹4,600.00" lines. */
  function paymentsShown(): string[] {
    const panel = screen.getByRole('region', { name: 'Who pays whom' })
    return within(panel)
      .queryAllByRole('listitem')
      .map((item) => item.textContent ?? '')
  }

  function expected(vector: VectorLedger): string[] {
    return vector.expectedPayments.map((p) => `${demoName(p.fromMemberId)} pays ${demoName(p.toMemberId)}${formatMoney(p.amountMinor)}`)
  }

  it('tells a signed-out visitor what Barabar is and offers the two ways in', async () => {
    const server = fakeServer()
    const router = renderApp('/')

    expect(await screen.findByRole('heading', { level: 1, name: 'Shared costs, kept even.' })).toBeTruthy()
    expect(router.state.location.pathname).toBe('/')
    expect(screen.getAllByRole('link', { name: 'Create an account' }).every((a) => a.getAttribute('href') === '/register')).toBe(true)
    expect(screen.getAllByRole('link', { name: 'Log in' }).every((a) => a.getAttribute('href') === '/login')).toBe(true)
    expect(screen.getByRole('heading', { level: 2, name: 'How it works' })).toBeTruthy()
    expect(screen.getByText('An example with made-up people. Nothing here is saved or sent anywhere.')).toBeTruthy()
    const legal = screen.getByRole('navigation', { name: 'Legal' })
    expect(within(legal).getByRole('link', { name: 'Privacy' }).getAttribute('href')).toBe('/privacy')
    expect(within(legal).getByRole('link', { name: 'Terms' }).getAttribute('href')).toBe('/terms')
    expect(screen.getByRole('main').id).toBe('main')
    // The page asks the server for nothing but whether there is a session.
    expect(server.requests.map((r) => `${r.method} ${r.path}`)).toEqual(['POST /api/v1/auth/refresh'])
  })

  it('sends a signed-in visitor straight to their overview', async () => {
    fakeServer({ 'POST /api/v1/auth/refresh': () => jsonResponse(200, session()) })
    const router = renderApp('/')
    expect(await screen.findByRole('heading', { level: 1, name: 'Hello, Asha.' })).toBeTruthy()
    expect(router.state.location.pathname).toBe('/overview')
  })

  it('shows the example with all three expenses, matching the shared vector to the paisa', async () => {
    fakeServer()
    renderApp('/')
    await screen.findByRole('heading', { level: 1, name: 'Shared costs, kept even.' })
    const all = vectorFor('demo: villa split equally, dinner, train tickets')

    expect(paymentsShown()).toEqual(expected(all))
    expect(screen.getByText('3 payments settle everything.')).toBeTruthy()
    expect(screen.getByText('₹22,400.00 in all')).toBeTruthy()
    // Every person's balance, signed, with words as well as colour.
    const panel = screen.getByRole('region', { name: 'Who pays whom' })
    expect(within(panel).getByText('+₹6,066.66')).toBeTruthy()
    expect(within(panel).getByText('−₹4,600.00')).toBeTruthy()
    expect(within(panel).getAllByText('gets back')).toHaveLength(2)
    expect(within(panel).getAllByText('owes')).toHaveLength(2)
    // The panel is announced when it changes.
    expect(panel.getAttribute('aria-live')).toBe('polite')
  })

  it('follows each tick and the way the villa is split, still matching the vectors', async () => {
    const server = fakeServer()
    renderApp('/')
    await screen.findByRole('heading', { level: 1, name: 'Shared costs, kept even.' })
    const before = server.requests.length

    await userEvent.click(screen.getByRole('radio', { name: 'By shares' }))
    expect(paymentsShown()).toEqual(expected(vectorFor('demo: villa by shares, dinner, train tickets')))
    expect(screen.getByText(/Asha and Rohit took the bigger room/).textContent).toContain('Asha ₹3,600.00, Rohit ₹3,600.00, Meera ₹2,400.00, Kabir ₹2,400.00.')

    await userEvent.click(screen.getByRole('checkbox', { name: 'Dinner at the shack' }))
    expect(paymentsShown()).toEqual(expected(vectorFor('demo: villa by shares, train tickets')))

    // Without the villa there is nothing to choose a split for.
    await userEvent.click(screen.getByRole('checkbox', { name: 'Villa for two nights' }))
    expect(screen.queryByRole('radio', { name: 'By shares' })).toBeNull()
    expect(paymentsShown()).toEqual(expected(vectorFor('demo: train tickets')))

    await userEvent.click(screen.getByRole('checkbox', { name: 'Train tickets' }))
    expect(paymentsShown()).toEqual([])
    expect(screen.getByText('Nothing to split yet. Tick an expense.')).toBeTruthy()
    expect(within(screen.getByRole('region', { name: 'Who pays whom' })).getAllByText('is square')).toHaveLength(4)

    // The dinner alone: one third each, and the odd paisa goes to one person, not lost.
    await userEvent.click(screen.getByRole('checkbox', { name: 'Dinner at the shack' }))
    expect(paymentsShown()).toEqual(expected(vectorFor('demo: dinner')))
    expect(paymentsShown()).toEqual(['Asha pays Rohit₹1,333.34', 'Meera pays Rohit₹1,333.33'])

    // All of that happened in the browser: nothing was sent.
    expect(server.requests.length).toBe(before)
  })

  it('leads from the landing page to registration', async () => {
    fakeServer()
    const router = renderApp('/')
    await userEvent.click((await screen.findAllByRole('link', { name: 'Create an account' }))[0])
    expect(await screen.findByRole('heading', { level: 1, name: 'Create your account.' })).toBeTruthy()
    expect(router.state.location.pathname).toBe('/register')
  })
})

describe('legal pages', () => {
  it.each([
    ['/privacy', 'Privacy policy', 12, 'Terms of use', '/terms'],
    ['/terms', 'Terms of use', 9, 'Privacy policy', '/privacy'],
  ])('%s is a readable page with a table of contents that matches its sections', async (path, title, count, other, otherPath) => {
    const server = fakeServer()
    renderApp(path)
    expect(await screen.findByRole('heading', { level: 1, name: title })).toBeTruthy()

    const contents = screen.getByRole('navigation', { name: 'On this page' })
    const links = within(contents).getAllByRole('link')
    expect(links).toHaveLength(count)
    const sections = screen.getAllByRole('heading', { level: 2 }).filter((h) => /^\d+\. /.test(h.textContent ?? ''))
    expect(sections.map((h) => h.textContent)).toEqual(links.map((a) => a.textContent))
    // Every entry points at a section that exists.
    for (const link of links) {
      const id = (link.getAttribute('href') ?? '').slice(1)
      expect(document.getElementById(id)?.tagName).toBe('SECTION')
    }
    expect(screen.getByText(/^Last updated \d{1,2} \w+ \d{4}$/)).toBeTruthy()
    expect(within(screen.getByRole('main')).getByRole('link', { name: other }).getAttribute('href')).toBe(otherPath)
    // Public: readable without an account, and it does not pretend to have a contact address it lacks.
    expect(screen.getAllByText(/has no contact address/).length).toBeGreaterThan(0)
    expect(server.calls('POST /api/v1/auth/refresh')).toHaveLength(1)
  })

  it('says what the app really does with data: one cookie, nothing sold, and what deleting erases', async () => {
    fakeServer()
    renderApp('/privacy')
    await screen.findByRole('heading', { level: 1, name: 'Privacy policy' })

    expect(screen.getByText('barabar_refresh')).toBeTruthy()
    expect(screen.getByText(/we do not sell or rent your information/)).toBeTruthy()
    expect(screen.getByText(/They never see your email address or your phone number/)).toBeTruthy()
    expect(screen.getByText(/They stay under the name "Deleted user"/)).toBeTruthy()
  })

  it('offers a signed-in reader the way back into the app instead of log in', async () => {
    fakeServer({ 'POST /api/v1/auth/refresh': () => jsonResponse(200, session()) })
    renderApp('/terms')
    expect((await screen.findByRole('link', { name: 'Open Barabar' })).getAttribute('href')).toBe('/overview')
    expect(screen.queryByRole('link', { name: 'Log in' })).toBeNull()
  })

  it('is linked from the sign-up page, which says what creating an account agrees to', async () => {
    fakeServer()
    renderApp('/register')
    await screen.findByRole('heading', { level: 1, name: 'Create your account.' })

    expect(screen.getByRole('link', { name: 'Terms of use' }).getAttribute('href')).toBe('/terms')
    expect(screen.getByRole('link', { name: 'Privacy policy' }).getAttribute('href')).toBe('/privacy')
    const legal = screen.getByRole('navigation', { name: 'Legal' })
    expect(within(legal).getAllByRole('link')).toHaveLength(2)
  })
})
