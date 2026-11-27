import { expect, test } from '@playwright/test'
import type { Locator, Page } from '@playwright/test'

/**
 * Phase 8 in a real browser, against the real backend and database:
 * the landing page and its example, the legal pages, landing to registration, the Account
 * page, and deleting an account, including how a deleted account looks to someone who
 * shared a circle with it.
 *
 * Every run registers fresh accounts, so it can be repeated against the same database.
 * It registers two accounts per run; the server allows 20 registrations an hour from one address.
 *
 * Set E2E_SCREENSHOTS to a folder to save screenshots of each screen there.
 */

const SHOTS = process.env.E2E_SCREENSHOTS
const run = Date.now().toString(36)
const asha = { name: 'Asha Rao', email: `asha.${run}@example.com` }
const rohit = { name: 'Rohit Verma', email: `rohit.${run}@example.com` }
// Test values for this run's throwaway accounts only.
const FIRST_PASSWORD = `first-${run}-ledger`
const NEW_PASSWORD = `second-${run}-ledger`
const TRIP = `Trip ${run}`
const SOLO = `Solo ${run}`

async function shot(page: Page, name: string, fullPage = true) {
  if (!SHOTS) return
  // Let entrance animations settle so the picture is of the finished screen.
  await page.waitForTimeout(500)
  await page.screenshot({ path: `${SHOTS}/${name}.png`, fullPage })
}

function nav(page: Page, name: string): Locator {
  return page.getByRole('navigation', { name: 'Main' }).getByRole('link', { name })
}

async function noSidewaysScroll(page: Page) {
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true)
}

async function register(page: Page, who: { name: string; email: string }) {
  await page.getByLabel('Your name').fill(who.name)
  await page.getByLabel('Email').fill(who.email)
  await page.getByLabel('Password', { exact: true }).fill(FIRST_PASSWORD)
  await page.getByRole('button', { name: 'Create account' }).click()
  await expect(page.getByRole('heading', { level: 1 })).toHaveText(`Hello, ${who.name.split(' ')[0]}.`)
}

async function newCircle(page: Page, name: string) {
  await nav(page, 'Circles').click()
  await page.getByRole('button', { name: 'New circle' }).click()
  const dialog = page.getByRole('dialog', { name: 'New circle' })
  await dialog.getByLabel('Name').fill(name)
  await dialog.getByRole('button', { name: 'Create circle' }).click()
  await expect(page.getByRole('heading', { level: 1 })).toHaveText(name)
}

/** What the example's "who pays whom" panel lists, one line per payment. */
async function payments(page: Page): Promise<string[]> {
  const items = page.getByRole('region', { name: 'Who pays whom' }).getByRole('listitem')
  return (await items.allInnerTexts()).map((text) => text.replace(/\s+/g, ' ').trim())
}

test('landing page, legal pages, and from the landing page to an account that is then deleted', async ({ page, browser }) => {
  await test.step('Landing: what it is, and an example that works in the browser', async () => {
    await page.goto('/')
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Shared costs, kept even.')
    await expect(page).toHaveTitle('Barabar')

    // The figures of the shared vector "demo: villa split equally, dinner, train tickets".
    expect(await payments(page)).toEqual(['Kabir pays Asha ₹4,600.00', 'Rohit pays Asha ₹1,466.66', 'Rohit pays Meera ₹466.67'])
    await shot(page, '01-landing')

    await page.locator('label').filter({ hasText: /^By shares$/ }).click()
    expect(await payments(page)).toEqual(['Kabir pays Asha ₹4,000.00', 'Rohit pays Asha ₹1,466.66', 'Rohit pays Meera ₹1,066.67'])
    // By keyboard: untick the dinner with Space.
    await page.getByRole('checkbox', { name: 'Dinner at the shack' }).focus()
    await page.keyboard.press('Space')
    // The shared vector "demo: villa by shares, train tickets".
    expect(await payments(page)).toEqual(['Rohit pays Asha ₹5,200.00', 'Kabir pays Meera ₹2,400.00', 'Kabir pays Asha ₹1,600.00'])
    await page.getByRole('region', { name: 'See it work' }).scrollIntoViewIfNeeded()
    await shot(page, '02-landing-example-by-shares', false)

    // The example sent nothing to the server.
    const calls: string[] = []
    page.on('request', (request) => {
      if (request.url().includes('/api/')) calls.push(request.url())
    })
    await page.getByRole('checkbox', { name: 'Train tickets' }).click()
    await page.getByRole('checkbox', { name: 'Villa for two nights' }).click()
    await expect(page.getByText('Nothing to split yet. Tick an expense.')).toBeVisible()
    expect(calls).toEqual([])
  })

  await test.step('Landing at phone width', async () => {
    await page.setViewportSize({ width: 390, height: 844 })
    await page.goto('/')
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Shared costs, kept even.')
    await noSidewaysScroll(page)
    await shot(page, '03-landing-phone')
    await page.setViewportSize({ width: 1440, height: 900 })
  })

  await test.step('Legal pages: reached from the footer, opened at the top, with working contents', async () => {
    await page.goto('/')
    await page.getByRole('navigation', { name: 'Legal' }).getByRole('link', { name: 'Privacy' }).click()
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Privacy policy')
    // A new page starts at its top, even though the link was at the foot of a long one.
    expect(await page.evaluate(() => window.scrollY)).toBe(0)
    await shot(page, '04-privacy', false)

    await page.getByRole('navigation', { name: 'On this page' }).getByRole('link', { name: /Deleting your account/ }).click()
    await expect(page).toHaveURL(/#deleting$/)
    await expect(page.getByRole('heading', { name: /Deleting your account/ })).toBeInViewport()

    await page.getByRole('main').getByRole('link', { name: 'Terms of use' }).click()
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Terms of use')
    expect(await page.evaluate(() => window.scrollY)).toBe(0)
    await shot(page, '05-terms', false)
    await page.setViewportSize({ width: 390, height: 844 })
    await noSidewaysScroll(page)
    await page.setViewportSize({ width: 1440, height: 900 })
  })

  await test.step('From the landing page to a new account', async () => {
    await page.goto('/')
    await page.getByRole('main').getByRole('link', { name: 'Create an account' }).first().click()
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Create your account.')
    await expect(page.getByRole('link', { name: 'Terms of use' })).toBeVisible()
    await register(page, asha)
    // Signed in, the landing page has nothing to offer: it leads straight to the overview.
    await page.goto('/')
    await expect(page).toHaveURL(/\/overview$/)
  })

  await test.step('Account: profile', async () => {
    await page.getByRole('link', { name: /Your account/ }).click()
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Your account')
    const profile = page.getByRole('region', { name: 'Profile' })
    await expect(profile.getByText(asha.email)).toBeVisible()
    await expect(profile.getByText(/Not confirmed yet/)).toBeVisible()

    await profile.getByLabel('Phone number (optional)').fill('98765 43210')
    await profile.getByRole('button', { name: 'Save profile' }).click()
    await expect(profile.getByText('Enter the number with its country code, like +919876543210.')).toBeVisible()

    await profile.getByLabel('Your name').fill('Asha R. Rao')
    await profile.getByLabel('Phone number (optional)').fill('+91 98765 43210')
    await profile.getByRole('button', { name: 'Save profile' }).click()
    await expect(profile.getByText('Saved', { exact: true })).toBeVisible()
    await expect(profile.getByLabel('Phone number (optional)')).toHaveValue('+919876543210')
    await expect(page.getByRole('link', { name: /Asha R\. Rao/ })).toBeVisible()
    await shot(page, '06-account')

    // It was really stored: a reload shows the same.
    await page.reload()
    await expect(page.getByRole('region', { name: 'Profile' }).getByLabel('Your name')).toHaveValue('Asha R. Rao')
  })

  await test.step('Account: change the password, and stay signed in here', async () => {
    const security = page.getByRole('region', { name: 'Security' })
    await security.getByLabel('Current password').fill('not the right one')
    await security.getByLabel('New password').fill(NEW_PASSWORD)
    await security.getByRole('button', { name: 'Change password' }).click()
    await expect(security.getByText("Your current password isn't right.")).toBeVisible()

    await security.getByLabel('Current password').fill(FIRST_PASSWORD)
    await security.getByRole('button', { name: 'Change password' }).click()
    await expect(security.getByText(/Password changed\. Every other device has been signed out/)).toBeVisible()

    // This browser was given a new session: a reload, which needs the cookie, still finds us signed in.
    await page.reload()
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Your account')

    await page.getByRole('region', { name: 'Security' }).getByRole('button', { name: 'Log out' }).click()
    await expect(page).toHaveURL(/\/login$/)
    await page.getByLabel('Email').fill(asha.email)
    await page.getByLabel('Password', { exact: true }).fill(FIRST_PASSWORD)
    await page.getByRole('button', { name: 'Log in' }).click()
    await expect(page.getByRole('alert')).toContainText("don't match")
    await page.getByLabel('Password', { exact: true }).fill(NEW_PASSWORD)
    await page.getByRole('button', { name: 'Log in' }).click()
    // Logging in returns you to the page you were on.
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Your account')
  })

  let invite = ''
  await test.step('Two circles; an expense added from the "Add expense" button in the rail', async () => {
    // Before there is a circle, the button says what is needed first.
    await page.getByRole('complementary').getByRole('button', { name: 'Add expense' }).click()
    await expect(page.getByRole('dialog', { name: 'Add expense' }).getByText(/you are not in one yet/)).toBeVisible()
    await page.keyboard.press('Escape')

    await newCircle(page, SOLO)
    await newCircle(page, TRIP)
    await page.getByRole('button', { name: 'Add a person' }).click()
    await page.getByLabel('Their name').fill('Rohit')
    await page.getByRole('button', { name: 'Add to circle' }).click()
    const done = page.getByRole('dialog', { name: 'Rohit is in the circle' })
    invite = await done.getByLabel('Invite link for Rohit').inputValue()
    await done.getByRole('button', { name: 'Done' }).click()

    // From another page altogether: choose the circle, then the usual form.
    await nav(page, 'Activity').click()
    await page.getByRole('complementary').getByRole('button', { name: 'Add expense' }).click()
    const picker = page.getByRole('dialog', { name: 'Add expense' })
    await expect(picker.getByText('Which circle is it for?')).toBeVisible()
    await picker.getByRole('button', { name: new RegExp(TRIP) }).click()
    const form = page.getByRole('dialog', { name: 'Add expense' })
    await form.getByLabel('What was it for?').fill('Train tickets')
    await form.getByLabel('Amount', { exact: true }).fill('900')
    await form.getByRole('button', { name: 'Add expense' }).click()
    await expect(page.getByText('Expense added')).toBeVisible()
  })

  const other = await browser.newContext({ viewport: { width: 1440, height: 900 } })
  const rohitPage = await other.newPage()
  await test.step('A second person joins the trip through the invite link', async () => {
    await rohitPage.goto('/register')
    await register(rohitPage, rohit)
    await rohitPage.goto(invite)
    await rohitPage.getByRole('button', { name: 'Join circle' }).click()
    await expect(rohitPage.getByRole('heading', { level: 1 })).toHaveText(TRIP)
    await expect(rohitPage.getByRole('region', { name: 'Balances' }).getByText(/You pay Asha R\. Rao|You pay Asha/)).toBeVisible()
  })

  await test.step('Delete the account: see what it affects, confirm with the word and the password', async () => {
    await page.getByRole('link', { name: /Your account/ }).click()
    await page.getByRole('button', { name: 'Delete account' }).click()
    const dialog = page.getByRole('dialog', { name: 'Delete your account?' })
    await expect(dialog.getByText(`${TRIP}: you are owed ₹450.00`)).toBeVisible()
    await expect(dialog.getByRole('heading', { name: 'This circle will be deleted' })).toBeVisible()
    await expect(dialog.getByText(SOLO)).toBeVisible()
    await expect(dialog.getByText(`${TRIP}: Rohit`)).toBeVisible()

    const confirm = dialog.getByRole('button', { name: 'Delete account' })
    await expect(confirm).toBeDisabled()
    await expect(confirm).not.toBeFocused()
    await dialog.getByLabel('Type DELETE to confirm').fill('DELETE')
    await dialog.getByLabel('Your password').fill('not the right one')
    await shot(page, '07-delete-account', false)
    await confirm.click()
    await expect(dialog.getByText("That password isn't right.")).toBeVisible()
    await expect(page).toHaveURL(/\/account$/)

    await dialog.getByLabel('Your password').fill(NEW_PASSWORD)
    await confirm.click()
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Your account is deleted.')
    await shot(page, '08-goodbye', false)
  })

  await test.step('Afterwards: signed out for good, and nothing signs in', async () => {
    await page.goto('/overview')
    await expect(page).toHaveURL(/\/login$/)
    await page.getByLabel('Email').fill(asha.email)
    await page.getByLabel('Password', { exact: true }).fill(NEW_PASSWORD)
    await page.getByRole('button', { name: 'Log in' }).click()
    await expect(page.getByRole('alert')).toContainText("don't match")
    // The goodbye page is not shown to someone who just types its address.
    await page.goto('/goodbye')
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Shared costs, kept even.')
  })

  await test.step('What the other person sees: the same balance, a "Deleted user", and the admin role', async () => {
    await rohitPage.reload()
    await expect(rohitPage.getByRole('heading', { level: 1 })).toHaveText(TRIP)
    // The debt did not go away with the account.
    await expect(rohitPage.getByRole('region', { name: 'Balances' }).getByText('You pay Deleted user')).toBeVisible()
    await expect(rohitPage.getByRole('region', { name: 'Balances' }).getByText('₹450.00').first()).toBeVisible()
    const gone = rohitPage.getByRole('button', { name: /^Manage Deleted user/ })
    await expect(gone).toContainText('Account deleted')
    // Rohit was the longest-standing member with an account, so the circle is now his to run.
    await expect(rohitPage.getByRole('button', { name: /^Manage Rohit/ })).toContainText('Admin')
    await shot(rohitPage, '09-circle-with-deleted-user')

    await gone.click()
    const member = rohitPage.getByRole('dialog', { name: 'Deleted user' })
    await expect(member.getByText(/Once they are settled up, an admin can remove them/)).toBeVisible()
    await expect(member.getByRole('button', { name: /invite link/i })).toHaveCount(0)
    await expect(member.getByRole('button', { name: 'Make admin' })).toHaveCount(0)
    await rohitPage.keyboard.press('Escape')

    await rohitPage.getByRole('link', { name: 'Activity in this circle' }).click()
    await expect(rohitPage.getByText('Someone deleted their Barabar account. They stay as "Deleted user" until they are settled up')).toBeVisible()
    await expect(rohitPage.getByText('Barabar made Rohit an admin')).toBeVisible()
    // Nothing in the timeline still carries the name.
    await expect(rohitPage.getByRole('main').getByText(/Asha/)).toHaveCount(0)
    await shot(rohitPage, '10-activity-after-deletion')
  })

  await other.close()
})
