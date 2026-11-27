import AxeBuilder from '@axe-core/playwright'
import { expect, test } from '@playwright/test'
import type { Page } from '@playwright/test'

/**
 * A basic accessibility audit in a real browser: an automated rule scan (axe, WCAG 2 A and AA)
 * of every page and dialog built so far, then keyboard use, focus and form errors.
 *
 * It signs in as a seeded development account, so the backend must have been started on an
 * empty database under the "dev" profile (see README, "Sample data").
 */

const EMAIL = 'asha@barabar.localhost'
// The development seed's shared password (backend DevSeed.PASSWORD, also in the README).
const PASSWORD = 'barabar-demo-2026'

// The server limits log-in attempts, so the signed-in tests share one session
// instead of logging in each time, and run one after another.
test.describe.configure({ mode: 'serial' })
let signedIn: Page

test.beforeAll(async ({ browser }) => {
  const context = await browser.newContext({ viewport: { width: 1440, height: 900 } })
  signedIn = await context.newPage()
  await signedIn.goto('/login')
  await signedIn.getByLabel('Email').fill(EMAIL)
  await signedIn.getByLabel('Password', { exact: true }).fill(PASSWORD)
  await signedIn.getByRole('button', { name: 'Log in' }).click()
  await expect(signedIn.getByRole('heading', { level: 1 })).toHaveText('Hello, Asha.')
})

test.afterAll(async () => {
  await signedIn.context().close()
})

/** The shared signed-in page, back at the overview and at desktop width. */
async function signIn(): Promise<Page> {
  await signedIn.setViewportSize({ width: 1440, height: 900 })
  await signedIn.goto('/overview')
  await expect(signedIn.getByRole('heading', { level: 1 })).toHaveText('Hello, Asha.')
  return signedIn
}

/** Rule violations on the current screen, one readable line each. */
async function violations(page: Page): Promise<string[]> {
  // Let entrance animations finish: a half-faded dialog gives false contrast readings.
  await page.waitForTimeout(400)
  const results = await new AxeBuilder({ page }).withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa']).analyze()
  return results.violations.flatMap((v) => v.nodes.map((n) => `[${v.impact}] ${v.id}: ${n.target.join(' ')} — ${n.failureSummary?.split('\n')[1]?.trim()}`))
}

async function openGoa(page: Page) {
  await page.getByRole('navigation', { name: 'Main' }).getByRole('link', { name: 'Circles' }).click()
    // Wait for the page change: until then the overview, which also mentions the circle, is still on screen.
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Circles')
  await page.getByRole('link', { name: /Goa 2026/ }).click()
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Goa 2026')
  await expect(page.getByRole('region', { name: 'Balances' }).getByText('Who pays whom')).toBeVisible()
}

test.describe('automated rule scan', () => {
  test('signed-out pages', async ({ page }) => {
    const found: Record<string, string[]> = {}
    for (const path of ['/', '/privacy', '/terms', '/login', '/register', '/forgot-password', '/reset-password', '/verify-email', '/join', '/no-such-page']) {
      await page.goto(path)
      await expect(page.getByRole('heading', { level: 1 })).toBeVisible()
      found[path] = await violations(page)
    }
    // Field errors on screen.
    await page.goto('/login')
    await page.getByRole('button', { name: 'Log in' }).click()
    found['/login with errors'] = await violations(page)
    // The landing page's example in another state, and at phone width.
    await page.goto('/')
    await page.locator('label').filter({ hasText: /^By shares$/ }).click()
    await page.getByRole('checkbox', { name: 'Train tickets' }).click()
    found['/ with the example changed'] = await violations(page)
    await page.setViewportSize({ width: 375, height: 812 })
    found['/ at phone width'] = await violations(page)
    await page.goto('/privacy')
    await expect(page.getByRole('heading', { level: 1 })).toBeVisible()
    found['/privacy at phone width'] = await violations(page)
    expect(found).toEqual(Object.fromEntries(Object.keys(found).map((k) => [k, []])))
  })

  test('signed-in pages', async () => {
    const page = await signIn()
    const found: Record<string, string[]> = {}
    found['overview'] = await violations(page)

    await page.getByRole('navigation', { name: 'Main' }).getByRole('link', { name: 'Circles' }).click()
    // Wait for the page change: until then the overview, which also mentions the circle, is still on screen.
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Circles')
    await expect(page.getByRole('link', { name: /Goa 2026/ })).toBeVisible()
    found['circles'] = await violations(page)

    await openGoa(page)
    found['circle'] = await violations(page)

    await page.getByRole('link', { name: 'See all expenses' }).click()
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Expenses in Goa 2026')
    await expect(page.getByLabel('From')).toBeVisible()
    found['circle expenses'] = await violations(page)

    await page.goBack()
    await page.getByRole('link', { name: 'Circle settings' }).click()
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Circle settings')
    found['circle settings'] = await violations(page)

    await page.goto('/expenses')
    await expect(page.getByText(/Goa 2026 · /).first()).toBeVisible()
    found['all expenses'] = await violations(page)

    await page.getByRole('navigation', { name: 'Main' }).getByRole('link', { name: 'Activity' }).click()
    // Any entry will do: each run of this file adds entries of its own, so no particular one stays on the first page.
    await expect(page.getByRole('main').getByRole('listitem').first()).toBeVisible()
    found['activity'] = await violations(page)

    await page.getByRole('navigation', { name: 'Main' }).getByRole('link', { name: 'Insights' }).click()
    await expect(page.getByRole('region', { name: 'By month' }).getByRole('img').first()).toBeVisible()
    found['insights'] = await violations(page)
    await page.getByText('Show these figures as a table').click()
    await page.locator('label').filter({ hasText: /^Custom$/ }).click()
    await page.getByLabel('From').fill('2020-01-01')
    await expect(page.getByText('Choose a period of 24 months or less.')).toBeVisible()
    found['insights, custom range with an error'] = await violations(page)

    await page.goto('/circles')
    await page.getByRole('link', { name: /^Flat 4B/ }).click()
    await page.getByRole('link', { name: 'Repeating expenses' }).click()
    await expect(page.getByRole('listitem').filter({ hasText: 'Rent' })).toBeVisible()
    found['repeating expenses'] = await violations(page)
    await page.getByRole('button', { name: 'Add repeating expense' }).click()
    await expect(page.getByRole('dialog', { name: 'Add repeating expense' })).toBeVisible()
    found['add repeating expense'] = await violations(page)
    await page.keyboard.press('Escape')

    await page.goto('/account')
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Your account')
    found['account'] = await violations(page)
    // With field errors on screen.
    await page.getByRole('region', { name: 'Profile' }).getByLabel('Phone number (optional)').fill('12345')
    await page.getByRole('region', { name: 'Profile' }).getByRole('button', { name: 'Save profile' }).click()
    await page.getByRole('region', { name: 'Security' }).getByRole('button', { name: 'Change password' }).click()
    await expect(page.getByText('Enter your current password.')).toBeVisible()
    await expect(page.getByText(/Enter the number with its country code/)).toBeVisible()
    found['account with errors'] = await violations(page)
    await page.getByRole('button', { name: 'Delete account' }).click()
    await expect(page.getByRole('dialog', { name: 'Delete your account?' }).getByLabel('Type DELETE to confirm')).toBeVisible()
    found['delete account'] = await violations(page)
    await page.keyboard.press('Escape')
    await page.getByRole('complementary').getByRole('button', { name: 'Add expense' }).click()
    await expect(page.getByRole('dialog', { name: 'Add expense' }).getByText('Which circle is it for?')).toBeVisible()
    found['add expense from the rail'] = await violations(page)
    await page.keyboard.press('Escape')

    expect(found).toEqual(Object.fromEntries(Object.keys(found).map((k) => [k, []])))
  })

  test('dialogs', async () => {
    const page = await signIn()
    await openGoa(page)
    const found: Record<string, string[]> = {}

    await page.getByRole('region', { name: 'Expenses' }).getByRole('button', { name: 'Add expense' }).click()
    const add = page.getByRole('dialog', { name: 'Add expense' })
    await add.getByRole('button', { name: 'More options' }).click()
    await add.locator('label').filter({ hasText: /^Percentages$/ }).click()
    found['add expense'] = await violations(page)
    // With validation messages showing.
    await add.getByRole('button', { name: 'Add expense' }).click()
    found['add expense with errors'] = await violations(page)
    await page.keyboard.press('Escape')

    await page.getByRole('region', { name: 'Expenses' }).getByRole('button', { name: /Villa for four nights/ }).click()
    await expect(page.getByRole('dialog', { name: 'Villa for four nights' })).toBeVisible()
    found['expense detail'] = await violations(page)
    await page.keyboard.press('Escape')

    await page.getByRole('button', { name: 'Settle up' }).click()
    const settle = page.getByRole('dialog', { name: 'Settle up' })
    await settle.getByText('A different payment').click()
    found['settle up'] = await violations(page)
    await page.keyboard.press('Escape')

    await page.getByRole('button', { name: 'Add a person' }).click()
    await expect(page.getByRole('dialog', { name: 'Add a person' })).toBeVisible()
    found['add a person'] = await violations(page)
    await page.keyboard.press('Escape')

    await page.getByRole('button', { name: /^Manage Kabir/ }).click()
    await expect(page.getByRole('dialog', { name: 'Kabir' })).toBeVisible()
    found['member'] = await violations(page)
    await page.keyboard.press('Escape')

    await page.getByRole('navigation', { name: 'Main' }).getByRole('link', { name: 'Circles' }).click()
    // Wait for the page change: until then the overview, which also mentions the circle, is still on screen.
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Circles')
    await page.getByRole('button', { name: 'New circle' }).click()
    await expect(page.getByRole('dialog', { name: 'New circle' })).toBeVisible()
    found['new circle'] = await violations(page)

    expect(found).toEqual(Object.fromEntries(Object.keys(found).map((k) => [k, []])))
  })

  test('phone width', async () => {
    const page = await signIn()
    await page.setViewportSize({ width: 375, height: 812 })
    const found: Record<string, string[]> = {}
    found['overview'] = await violations(page)
    await page.getByRole('navigation', { name: 'Main' }).getByRole('link', { name: 'Circles' }).click()
    // Wait for the page change: until then the overview, which also mentions the circle, is still on screen.
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Circles')
    await page.getByRole('link', { name: /Goa 2026/ }).click()
    await expect(page.getByRole('region', { name: 'Balances' }).getByText('Who pays whom')).toBeVisible()
    found['circle'] = await violations(page)
    await page.getByRole('link', { name: 'Your account' }).click()
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Your account')
    found['account'] = await violations(page)
    // The raised "Add" in the tab bar.
    await page.getByRole('navigation', { name: 'Main' }).getByRole('button', { name: 'Add expense' }).click()
    await expect(page.getByRole('dialog', { name: 'Add expense' }).getByText('Which circle is it for?')).toBeVisible()
    found['add expense from the tab bar'] = await violations(page)
    await page.keyboard.press('Escape')
    expect(found).toEqual(Object.fromEntries(Object.keys(found).map((k) => [k, []])))
  })
})

test.describe('keyboard', () => {
  test('logging in needs no mouse, and a skip link comes first', async ({ page }) => {
    await page.goto('/login')
    await expect(page.getByRole('heading', { level: 1 })).toBeVisible()
    await page.getByLabel('Email').focus()
    await page.keyboard.type(EMAIL)
    await page.keyboard.press('Tab')
    await page.keyboard.type(PASSWORD)
    await page.keyboard.press('Enter')
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Hello, Asha.')

    // After a fresh load, the first Tab reaches "Skip to content", which becomes visible and works.
    await page.reload()
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Hello, Asha.')
    await page.keyboard.press('Tab')
    const skip = page.getByRole('link', { name: 'Skip to content' })
    await expect(skip).toBeFocused()
    await expect(skip).toBeInViewport()
    await page.keyboard.press('Enter')
    await expect(page).toHaveURL(/#main$/)
  })

  test('every control on the circle page can be reached with Tab, in an order that follows the page', async () => {
    const page = await signIn()
    await openGoa(page)
    const wanted = ['Add expense', 'Search', 'Settle up', 'Simplify debts', 'Add a person', 'Manage Kabir', 'Circle settings', 'Log out']
    const reached: string[] = []
    await page.locator('body').click({ position: { x: 5, y: 5 } })
    for (let i = 0; i < 80; i++) {
      await page.keyboard.press('Tab')
      const name = await page.evaluate(() => {
        const el = document.activeElement as HTMLElement | null
        if (!el || el === document.body) return ''
        const labelled = el.getAttribute('aria-labelledby')
        const viaId = labelled ? labelled.split(' ').map((id) => document.getElementById(id)?.textContent ?? '').join(' ') : ''
        const label = (el as HTMLInputElement).labels?.[0]?.textContent ?? ''
        const name = (el.getAttribute('aria-label') || viaId || label || el.textContent || '').trim()
        // A focus stop with no name is reported by what it is, so it can be found.
        return name || `NAMELESS <${el.tagName.toLowerCase()} class="${el.className}">`
      })
      reached.push(name)
    }
    for (const name of wanted) expect(reached.some((r) => r.includes(name)), `Tab should reach "${name}"`).toBe(true)
    expect(reached.filter((name) => name.startsWith('NAMELESS'))).toEqual([])
  })


  test('a dialog opens from the keyboard, keeps focus inside, closes with Escape and hands focus back', async () => {
    const page = await signIn()
    await openGoa(page)
    const opener = page.getByRole('region', { name: 'Expenses' }).getByRole('button', { name: 'Add expense' })
    await opener.focus()
    await page.keyboard.press('Enter')
    const dialog = page.getByRole('dialog', { name: 'Add expense' })
    await expect(dialog).toBeVisible()
    // Focus starts in the first field, so typing works at once.
    await expect(dialog.getByLabel('What was it for?')).toBeFocused()

    for (let i = 0; i < 40; i++) {
      await page.keyboard.press(i % 5 === 4 ? 'Shift+Tab' : 'Tab')
      expect(await page.evaluate(() => document.activeElement?.closest('[role="dialog"]') !== null), 'focus stays in the dialog').toBe(true)
    }

    await page.keyboard.press('Escape')
    await expect(dialog).toBeHidden()
    await expect(opener).toBeFocused()
  })

  test('chips and the switch work from the keyboard', async () => {
    const page = await signIn()
    await openGoa(page)
    const expenses = page.getByRole('region', { name: 'Expenses' })
    // Category chips are a radio group: arrow keys move the choice.
    await expenses.getByRole('radio', { name: 'All' }).focus()
    await page.keyboard.press('ArrowRight')
    await expect(expenses.getByRole('radio', { name: 'Food & drinks' })).toBeChecked()
    await expect(expenses.getByRole('button', { name: /Seafood dinner/ })).toBeVisible()
    await expect(expenses.getByRole('button', { name: /Villa for four nights/ })).toHaveCount(0)
    await page.keyboard.press('ArrowLeft')
    await expect(expenses.getByRole('radio', { name: 'All' })).toBeChecked()

    // The switch flips with Space and says so.
    const toggle = page.getByRole('switch', { name: 'Simplify debts' })
    await toggle.focus()
    await page.keyboard.press('Space')
    await expect(toggle).toHaveAttribute('aria-checked', 'false')
    await expect(page.getByText('Debts are now shown pair by pair')).toBeVisible()
    // The switch ignores presses while its last change is still being saved; wait for that to finish.
    await expect(toggle).not.toHaveAttribute('aria-busy', 'true')
    await page.keyboard.press('Space')
    await expect(toggle).toHaveAttribute('aria-checked', 'true')
  })
})

test.describe('focus and form errors', () => {
  test('the bars of the month chart can be reached with Tab and say their month and amount', async () => {
    const page = await signIn()
    await page.getByRole('navigation', { name: 'Main' }).getByRole('link', { name: 'Insights' }).click()
    const bars = page.getByRole('region', { name: 'By month' }).getByRole('img')
    await expect(bars).toHaveCount(6)
    await bars.first().focus()
    await expect(bars.first()).toHaveAttribute('aria-label', /^[A-Z][a-z]+ \d{4}: ₹[\d,]+\.\d\d$/)
    for (let i = 1; i < 6; i++) {
      await page.keyboard.press('Tab')
      await expect(bars.nth(i)).toBeFocused()
    }
    // Focus on a bar is shown by an outline drawn on the bar itself.
    const stroke = await bars.last().locator('rect').last().evaluate((rect) => getComputedStyle(rect).strokeWidth)
    expect(stroke).toBe('2px')
  })

  test('whatever has keyboard focus shows a visible outline', async () => {
    const page = await signIn()
    await openGoa(page)

    /** The outline on the focused element, or on the wrapper that draws it for the element. */
    const outline = () =>
      page.evaluate(() => {
        let el = document.activeElement as HTMLElement | null
        for (let depth = 0; el && depth < 3; depth++, el = el.parentElement) {
          const style = getComputedStyle(el)
          if (style.outlineStyle !== 'none' && parseFloat(style.outlineWidth) >= 2) return `${style.outlineWidth} ${style.outlineStyle}`
        }
        return 'none'
      })

    const targets = {
      link: page.getByRole('link', { name: 'All circles' }),
      button: page.getByRole('region', { name: 'Expenses' }).getByRole('button', { name: 'Add expense' }),
      'text field': page.getByRole('region', { name: 'Expenses' }).getByLabel('Search'),
      chip: page.getByRole('region', { name: 'Expenses' }).getByRole('radio', { name: 'Travel' }),
      switch: page.getByRole('switch', { name: 'Simplify debts' }),
      'list row': page.getByRole('button', { name: /^Manage Kabir/ }),
    }
    const seen: Record<string, string> = {}
    for (const [kind, target] of Object.entries(targets)) {
      // Arrive by keyboard, as a keyboard user would: focus the element before, then Tab or arrow.
      await target.focus()
      await page.keyboard.press('Shift+Tab')
      await page.keyboard.press('Tab')
      seen[kind] = await outline()
    }
    expect(seen).toEqual(Object.fromEntries(Object.keys(targets).map((k) => [k, '2px solid'])))
  })

  test('a field error is announced with its field: marked invalid and tied to the message', async ({ page }) => {
    await page.goto('/register')
    await page.getByRole('button', { name: 'Create account' }).click()

    for (const label of ['Your name', 'Email']) {
      const field = page.getByLabel(label)
      await expect(field).toHaveAttribute('aria-invalid', 'true')
      const described = (await field.getAttribute('aria-describedby')) ?? ''
      const texts = await page.evaluate(
        (ids) => ids.split(' ').filter(Boolean).map((id) => document.getElementById(id)?.textContent ?? `MISSING #${id}`),
        described,
      )
      expect(texts.length, `${label} points at its message`).toBeGreaterThan(0)
      expect(texts.filter((t) => t.startsWith('MISSING')), `${label} points only at elements that exist`).toEqual([])
    }
    const password = page.getByLabel('Password', { exact: true })
    await expect(password).toHaveAttribute('aria-invalid', 'true')
    const ids = ((await password.getAttribute('aria-describedby')) ?? '').split(' ').filter(Boolean)
    const missing = await page.evaluate((list) => list.filter((id) => !document.getElementById(id)), ids)
    expect(missing, 'the password field points only at elements that exist').toEqual([])

    // A server-side failure is announced as an alert.
    await page.goto('/login')
    await page.getByLabel('Email').fill('nobody@example.com')
    await page.getByLabel('Password', { exact: true }).fill('not the password')
    await page.getByRole('button', { name: 'Log in' }).click()
    await expect(page.getByRole('alert')).toBeVisible()
  })

  test('confirmations and results are announced without stealing focus', async () => {
    const page = await signIn()
    await openGoa(page)
    const toggle = page.getByRole('switch', { name: 'Simplify debts' })
    await toggle.click()
    const toast = page.getByRole('status').filter({ hasText: 'Debts are now shown pair by pair' })
    await expect(toast).toBeVisible()
    await expect(toast).toHaveAttribute('aria-live', 'polite')
    await expect(toggle).toBeFocused()
    await expect(toggle).not.toHaveAttribute('aria-busy', 'true')
    await toggle.click()
    await expect(toggle).toHaveAttribute('aria-checked', 'true')
  })
})
