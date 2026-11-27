import { readFileSync } from 'node:fs'
import { expect, test } from '@playwright/test'
import type { Locator, Page } from '@playwright/test'

/**
 * The core journey: the whole milestone checklist in docs/DEVELOPMENT_ROADMAP.md, end to
 * end in a real browser against the real backend and database, with Google sign-in off.
 *
 * Emails are read from the backend's log (it must run with MAIL_MODE=log), whose path is
 * given in E2E_BACKEND_LOG. Every run uses fresh accounts, so it can be repeated against
 * the same database.
 */

const LOG = process.env.E2E_BACKEND_LOG
const run = Date.now().toString(36)
const asha = { name: 'Asha Journey', email: `asha.${run}@example.com` }
const rohit = { name: 'Rohit Journey', email: `rohit.${run}@example.com` }
// Test values for this run's throwaway accounts only.
const FIRST_PASSWORD = `first-${run}-ledger`
const NEW_PASSWORD = `second-${run}-ledger`
const GOA = `Goa ${run}`
const FLAT = `Flat ${run}`

/** The newest emailed link of one kind sent to one address, waiting for it to be written. */
async function emailedLink(kind: 'verify-email' | 'reset-password', to: string): Promise<string> {
  const pattern = new RegExp(`http://localhost:5173/${kind}#t=[\\w-]+`, 'g')
  for (let attempt = 0; attempt < 40; attempt++) {
    const log = readFileSync(LOG!, 'utf8')
    const mine = log.split('----- EMAIL (not sent) -----').filter((email) => email.includes(`To: ${to}`))
    const links = mine.flatMap((email) => email.match(pattern) ?? [])
    if (links.length > 0) return links[links.length - 1]
    await new Promise((resolve) => setTimeout(resolve, 250))
  }
  throw new Error(`No ${kind} email for ${to} appeared in ${LOG}`)
}

async function register(page: Page, who: { name: string; email: string }, password: string) {
  await page.goto('/register')
  await page.getByLabel('Your name').fill(who.name)
  await page.getByLabel('Email').fill(who.email)
  await page.getByLabel('Password', { exact: true }).fill(password)
  await page.getByRole('button', { name: 'Create account' }).click()
  await expect(page.getByRole('heading', { level: 1 })).toHaveText(`Hello, ${who.name.split(' ')[0]}.`)
}

async function logIn(page: Page, email: string, password: string) {
  await page.getByLabel('Email').fill(email)
  await page.getByLabel('Password', { exact: true }).fill(password)
  await page.getByRole('button', { name: 'Log in' }).click()
}

function nav(page: Page, name: string): Locator {
  return page.getByRole('navigation', { name: 'Main' }).getByRole('link', { name })
}

/** A choice chip: the visible label of a radio. */
function chip(scope: Locator, label: string): Locator {
  return scope.locator('label').filter({ hasText: new RegExp(`^${label}$`) })
}

async function newCircle(page: Page, name: string) {
  await nav(page, 'Circles').click()
  await page.getByRole('button', { name: 'New circle' }).click()
  const dialog = page.getByRole('dialog', { name: 'New circle' })
  await dialog.getByLabel('Name').fill(name)
  await dialog.getByRole('button', { name: 'Create circle' }).click()
  await expect(page.getByRole('heading', { level: 1 })).toHaveText(name)
}

/** Adds someone by name and returns the invite link the dialog shows. */
async function addPerson(page: Page, name: string): Promise<string> {
  await page.getByRole('button', { name: 'Add a person' }).click()
  await page.getByLabel('Their name').fill(name)
  await page.getByRole('button', { name: 'Add to circle' }).click()
  const done = page.getByRole('dialog', { name: `${name} is in the circle` })
  const link = await done.getByLabel(`Invite link for ${name}`).inputValue()
  await done.getByRole('button', { name: 'Done' }).click()
  return link
}

interface NewExpense {
  description: string
  amount: string
  split?: 'Exact amounts' | 'Percentages' | 'Shares'
  /** Field label → value, for the per-person boxes. */
  entries?: Record<string, string>
  category?: string
  /** People to leave out of the split. */
  without?: RegExp[]
}

async function addExpense(page: Page, expense: NewExpense) {
  await page.getByRole('region', { name: 'Expenses' }).getByRole('button', { name: 'Add expense' }).click()
  const dialog = page.getByRole('dialog', { name: 'Add expense' })
  await dialog.getByLabel('What was it for?').fill(expense.description)
  await dialog.getByLabel('Amount').fill(expense.amount)
  if (expense.split || expense.category || expense.without) {
    await dialog.getByRole('button', { name: 'More options' }).click()
    if (expense.split) await chip(dialog, expense.split).click()
    for (const person of expense.without ?? []) await dialog.getByRole('checkbox', { name: person }).uncheck()
    for (const [label, value] of Object.entries(expense.entries ?? {})) await dialog.getByLabel(label).fill(value)
    if (expense.category) await chip(dialog.getByRole('group', { name: 'Category' }), expense.category).click()
  }
  await dialog.getByRole('button', { name: 'Add expense' }).click()
  await expect(page.getByText('Expense added').last()).toBeVisible()
  await expect(dialog).toBeHidden()
}

function expenseRow(page: Page, description: string): Locator {
  return page.getByRole('region', { name: 'Expenses' }).getByRole('button', { name: new RegExp(description) })
}

/** Opens an expense and checks each person's share, as shown in its breakdown. */
async function expectShares(page: Page, description: string, shares: Record<string, string>) {
  await expenseRow(page, description).click()
  const dialog = page.getByRole('dialog', { name: description })
  for (const [person, amount] of Object.entries(shares)) {
    await expect(dialog.locator('div.py-3', { hasText: person }).filter({ hasText: amount })).toHaveCount(1)
  }
  await page.keyboard.press('Escape')
  await expect(dialog).toBeHidden()
}

test('the core journey, from a new account to a settled circle', async ({ page, browser }) => {
  test.skip(!LOG, 'Set E2E_BACKEND_LOG to the backend log file (backend started with MAIL_MODE=log).')
  const balances = page.getByRole('region', { name: 'Balances' })
  const expenses = page.getByRole('region', { name: 'Expenses' })

  await test.step('Authentication: register, verify by email, log out, reset the password, log in', async () => {
    await register(page, asha, FIRST_PASSWORD)
    await expect(page.getByText('Welcome to Barabar')).toBeVisible()
    await expect(page.getByText('Confirm your email')).toBeVisible()

    await page.goto(await emailedLink('verify-email', asha.email))
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Email confirmed.')
    await page.getByRole('link', { name: 'Continue' }).click()
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Hello, Asha.')
    await expect(page.getByText('Confirm your email')).toBeHidden()

    await page.getByRole('button', { name: 'Log out' }).click()
    await expect(page).toHaveURL(/\/login$/)

    await page.getByRole('link', { name: 'Forgot password?' }).click()
    await page.getByLabel('Email').fill(asha.email)
    await page.getByRole('button', { name: 'Send reset link' }).click()
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Check your email.')
    await page.goto(await emailedLink('reset-password', asha.email))
    await page.getByLabel('New password', { exact: true }).fill(NEW_PASSWORD)
    await page.getByLabel('Repeat new password').fill(NEW_PASSWORD)
    await page.getByRole('button', { name: 'Change password' }).click()
    await expect(page).toHaveURL(/\/login$/)

    // The old password no longer works; the new one does.
    await logIn(page, asha.email, FIRST_PASSWORD)
    await expect(page.getByRole('alert')).toBeVisible()
    await logIn(page, asha.email, NEW_PASSWORD)
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Hello, Asha.')
  })

  let rohitInvite = ''
  await test.step('Circles: create, edit and delete; placeholder members', async () => {
    await newCircle(page, 'Delete me')
    await page.getByRole('link', { name: 'Circle settings' }).click()
    await page.getByRole('button', { name: 'Delete circle' }).click()
    const confirm = page.getByRole('dialog', { name: 'Delete Delete me?' })
    await confirm.getByLabel('Type "Delete me" to confirm').fill('Delete me')
    await confirm.getByRole('button', { name: 'Delete circle' }).click()
    await expect(page).toHaveURL(/\/circles$/)
    await expect(page.getByRole('link', { name: /Delete me/ })).toHaveCount(0)

    await newCircle(page, 'Goa draft')
    await page.getByRole('link', { name: 'Circle settings' }).click()
    await page.getByLabel('Name').fill(GOA)
    await page.getByRole('button', { name: 'Save changes' }).click()
    await nav(page, 'Circles').click()
    await page.getByRole('link', { name: new RegExp(GOA) }).click()
    await expect(page.getByRole('heading', { level: 1 })).toHaveText(GOA)

    rohitInvite = await addPerson(page, 'Rohit')
    await addPerson(page, 'Meera')
    await expect(page.getByRole('heading', { name: '3 people' })).toBeVisible()
    await expect(page.getByText(/Not joined yet/)).toHaveCount(2)
  })

  await test.step('Expenses of all four split types, with exact shares; edit, delete', async () => {
    await addExpense(page, { description: 'Dinner', amount: '1200' })
    await addExpense(page, {
      description: 'Taxi', amount: '500', split: 'Exact amounts',
      entries: { 'Your amount': '100', "Rohit's amount": '150', "Meera's amount": '250' },
    })
    await addExpense(page, {
      description: 'Groceries', amount: '1000.01', split: 'Percentages',
      entries: { 'Your percentage': '50', "Rohit's percentage": '30', "Meera's percentage": '20' },
    })
    await addExpense(page, {
      description: 'Villa', amount: '9000', split: 'Shares', category: 'Home',
      entries: { 'Your shares': '1', "Rohit's shares": '2', "Meera's shares": '3' },
    })

    // Placeholders who have not joined are already part of each split.
    await expectShares(page, 'Dinner', { You: '₹400.00', Rohit: '₹400.00', Meera: '₹400.00' })
    await expectShares(page, 'Taxi', { You: '₹100.00', Rohit: '₹150.00', Meera: '₹250.00' })
    await expectShares(page, 'Groceries', { You: '₹500.01', Rohit: '₹300.00', Meera: '₹200.00' })
    await expectShares(page, 'Villa', { You: '₹1,500.00', Rohit: '₹3,000.00', Meera: '₹4,500.00' })

    // Edit: dinner was 1,500, not 1,200.
    await expenseRow(page, 'Dinner').click()
    await page.getByRole('dialog', { name: 'Dinner' }).getByRole('button', { name: 'Edit' }).click()
    const edit = page.getByRole('dialog', { name: 'Edit expense' })
    await edit.getByLabel('Amount').fill('1500')
    await edit.getByRole('button', { name: 'Save changes' }).click()
    await expect(page.getByText('Expense saved')).toBeVisible()
    await expectShares(page, 'Dinner', { You: '₹500.00', Rohit: '₹500.00', Meera: '₹500.00' })

    // Delete the taxi; it is restored from Activity further down.
    await expenseRow(page, 'Taxi').click()
    await page.getByRole('dialog', { name: 'Taxi' }).getByRole('button', { name: 'Delete' }).click()
    await page.getByRole('dialog', { name: 'Delete "Taxi"?' }).getByRole('button', { name: 'Delete expense' }).click()
    await expect(page.getByText('Expense deleted')).toBeVisible()
    await expect(expenseRow(page, 'Taxi')).toHaveCount(0)
    // Without the taxi: Rohit owes 500 + 300 + 3,000 and Meera 500 + 200 + 4,500.
    await expect(balances.getByText('₹9,000.00', { exact: true })).toBeVisible()
  })

  await test.step('Activity: every action is in the timeline, and the deleted expense is restored from it', async () => {
    await page.getByRole('link', { name: 'Activity in this circle' }).click()
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Activity')
    for (const sentence of [
      'You started the circle Goa draft',
      "You changed the circle's settings",
      'You added Rohit',
      'You added Meera',
      'You added Dinner, ₹1,200.00',
      'You added Villa, ₹9,000.00',
      'You changed Dinner, ₹1,500.00',
      'You deleted Taxi, ₹500.00',
    ]) {
      await expect(page.getByText(sentence, { exact: true })).toBeVisible()
    }
    await page.getByRole('button', { name: /^Restore: You deleted Taxi/ }).click()
    await expect(page.getByText('Expense restored')).toBeVisible()
    await expect(page.getByText('You restored Taxi, ₹500.00', { exact: true })).toBeVisible()
    await expect(page.getByRole('button', { name: /^Restore/ })).toHaveCount(0)

    await nav(page, 'Circles').click()
    await page.getByRole('link', { name: new RegExp(GOA) }).click()
    await expect(expenseRow(page, 'Taxi')).toBeVisible()
    // With the taxi back: 9,000 + 150 + 250.
    await expect(balances.getByText('₹9,400.00', { exact: true })).toBeVisible()
  })

  await test.step('A second person claims a placeholder through the invite link, and adds an expense', async () => {
    const context = await browser.newContext()
    const theirs = await context.newPage()
    await register(theirs, rohit, FIRST_PASSWORD)
    await theirs.goto(rohitInvite)
    await expect(theirs.getByRole('heading', { level: 1 })).toHaveText(`Join ${GOA}?`)
    await theirs.getByRole('button', { name: 'Join circle' }).click()
    await expect(theirs.getByRole('heading', { level: 1 })).toHaveText(GOA)

    // Everything recorded against "Rohit" before he had an account is now his.
    const theirBalances = theirs.getByRole('region', { name: 'Balances' })
    await expect(theirBalances.getByText('In this circle you owe')).toBeVisible()
    await expect(theirBalances.getByText('₹3,950.00', { exact: true }).first()).toBeVisible()
    // A member who is not an admin is told the setting, not offered the switch.
    await expect(theirBalances.getByText('Simplify debts is on.')).toBeVisible()
    await expect(theirs.getByRole('switch')).toHaveCount(0)

    // Rohit pays for a scooter that only he and Meera used, so Meera now owes him directly.
    await addExpense(theirs, { description: 'Scooter', amount: '600', without: [/Asha/] })
    await context.close()
  })

  await test.step('Balances: net position, simplified and pairwise debts, with the switch', async () => {
    await page.reload()
    // Asha +9,400. Rohit -3,950 + 300. Meera -5,450 - 300.
    await expect(balances.getByText("In this circle you're owed")).toBeVisible()
    await expect(balances.getByText('₹9,400.00', { exact: true }).first()).toBeVisible()

    const debts = balances.getByRole('button', { name: /^Settle: / })
    await expect(debts).toHaveCount(2)
    await expect(balances.getByRole('button', { name: 'Settle: Meera pays you ₹5,750.00' })).toBeVisible()
    await expect(balances.getByRole('button', { name: /^Settle: Rohit Journey pays you ₹3,650.00|^Settle: Rohit pays you ₹3,650.00/ })).toBeVisible()

    await balances.getByRole('switch', { name: 'Simplify debts' }).click()
    await expect(page.getByText('Debts are now shown pair by pair')).toBeVisible()
    await expect(debts).toHaveCount(3)
    await expect(balances.getByRole('button', { name: 'Settle: Meera pays you ₹5,450.00' })).toBeVisible()
    await expect(balances.getByRole('button', { name: /^Settle: Rohit.* pays you ₹3,950.00/ })).toBeVisible()
    await expect(balances.getByRole('button', { name: /^Settle: Meera pays Rohit.* ₹300.00/ })).toBeVisible()

    await balances.getByRole('switch', { name: 'Simplify debts' }).click()
    await expect(page.getByText('Debts are now simplified')).toBeVisible()
    await expect(debts).toHaveCount(2)
  })

  await test.step('Settlements: record the suggested payments until everyone is at zero', async () => {
    for (let remaining = 2; remaining > 0; remaining--) {
      await balances.getByRole('button', { name: /^Settle: / }).first().click()
      const dialog = page.getByRole('dialog', { name: 'Settle up' })
      await expect(dialog.getByText('Settles this debt in full.')).toBeVisible()
      await dialog.getByRole('button', { name: 'Record payment' }).click()
      await expect(dialog).toBeHidden()
      await expect(balances.getByRole('button', { name: /^Settle: / })).toHaveCount(remaining - 1)
    }
    await expect(balances.getByText("You're all square")).toBeVisible()
    await expect(balances.getByText('Everyone is square.')).toBeVisible()
    await expect(balances.getByText(/paid you/)).toHaveCount(2)
  })

  await test.step('Search: by text and by category, in one circle and across circles', async () => {
    await expenses.getByLabel('Search').fill('vil')
    await expect(expenseRow(page, 'Villa')).toBeVisible()
    await expect(expenseRow(page, 'Dinner')).toHaveCount(0)
    await expenses.getByLabel('Search').fill('')
    await chip(expenses.getByRole('group', { name: 'Category' }), 'Home').click()
    await expect(expenseRow(page, 'Villa')).toBeVisible()
    await expect(expenseRow(page, 'Groceries')).toHaveCount(0)
    await chip(expenses.getByRole('group', { name: 'Category' }), 'Shopping').click()
    await expect(expenses.getByText('No expenses match')).toBeVisible()
    await expenses.getByRole('button', { name: 'Clear filters' }).click()
    await expect(expenseRow(page, 'Dinner')).toBeVisible()

    // A second circle, so there is something to search across.
    await newCircle(page, FLAT)
    await addPerson(page, 'Neha')
    await addExpense(page, { description: 'Broadband', amount: '999' })

    await nav(page, 'Overview').click()
    await page.getByRole('link', { name: 'See all expenses' }).click()
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('All expenses')
    await expect(page.getByText(`${FLAT} · You paid ₹999.00`)).toBeVisible()
    await expect(page.getByText(`${GOA} · You paid ₹9,000.00`)).toBeVisible()
    await page.getByLabel('Search').fill('broad')
    await expect(page.getByRole('button', { name: /Broadband/ })).toBeVisible()
    await expect(page.getByRole('button', { name: /Villa/ })).toHaveCount(0)
    await page.getByLabel('Search').fill('')
    await chip(page.getByRole('group', { name: 'Category' }), 'Home').click()
    await expect(page.getByRole('button', { name: /Villa/ })).toBeVisible()
    await expect(page.getByRole('button', { name: /Broadband/ })).toHaveCount(0)
  })

  await test.step('Overview: the totals reflect every circle, and Activity shows both', async () => {
    await nav(page, 'Overview').click()
    const main = page.getByRole('main')
    // Goa is settled; in the flat Neha owes half of 999.
    await expect(main.locator('dt', { hasText: "You're owed" }).locator('+ dd')).toHaveText('₹499.50')
    await expect(main.locator('dt', { hasText: 'You owe' }).locator('+ dd')).toHaveText('₹0.00')
    const circles = main.getByRole('region', { name: 'Your circles' })
    await expect(circles.getByRole('link', { name: new RegExp(GOA) })).toContainText('settled')
    await expect(circles.getByRole('link', { name: new RegExp(FLAT) })).toContainText('₹499.50')
    await expect(main.getByRole('region', { name: 'Recent expenses' }).getByRole('listitem')).toHaveCount(5)

    await nav(page, 'Activity').click()
    await expect(page.getByText(`You added Broadband, ₹999.00, in ${FLAT}`, { exact: true })).toBeVisible()
    await expect(page.getByText(new RegExp(`recorded that Meera paid Asha Journey, ₹5,750\\.00, in ${GOA}`))).toBeVisible()
    await expect(page.getByText(new RegExp(`^Rohit( Journey)? joined ${GOA}$`))).toBeVisible()
  })
})
