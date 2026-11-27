import { readFileSync } from 'node:fs'
import { expect, test } from '@playwright/test'
import type { Page } from '@playwright/test'

/**
 * Phase 7 in a real browser: insights, the CSV download and repeating expenses.
 *
 * It signs in as a seeded development account, so the backend must have been started on an
 * empty database under the "dev" profile (see README, "Sample data"). Each run uses a
 * uniquely named repeating expense and deletes it again, so it can be repeated.
 *
 * Set E2E_SCREENSHOTS to a folder to save screenshots of each screen there.
 */

const EMAIL = 'asha@barabar.localhost'
// The development seed's shared password (backend DevSeed.PASSWORD, also in the README).
const PASSWORD = 'barabar-demo-2026'
const SHOTS = process.env.E2E_SCREENSHOTS
const WATER = `Water can ${Date.now().toString(36)}`

async function shot(page: Page, name: string, fullPage = true) {
  if (!SHOTS) return
  // Let entrance animations and toasts settle so the picture is of the finished screen.
  await page.waitForTimeout(500)
  await page.screenshot({ path: `${SHOTS}/${name}.png`, fullPage })
}

function nav(page: Page, name: string) {
  return page.getByRole('navigation', { name: 'Main' }).getByRole('link', { name })
}

/** "₹1,23,456.78" as paise. */
function paise(text: string): number {
  const match = /₹([\d,]+)\.(\d\d)/.exec(text)
  if (!match) throw new Error(`No amount in "${text}"`)
  return Number(match[1].replaceAll(',', '')) * 100 + Number(match[2])
}

async function openFlat(page: Page) {
  await nav(page, 'Circles').click()
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Circles')
  await page.getByRole('link', { name: /^Flat 4B/ }).click()
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Flat 4B')
}

test('insights, the CSV download and repeating expenses', async ({ page }) => {
  await page.goto('/login')
  await page.getByLabel('Email').fill(EMAIL)
  await page.getByLabel('Password', { exact: true }).fill(PASSWORD)
  await page.getByRole('button', { name: 'Log in' }).click()
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Hello, Asha.')

  await test.step('Insights: the breakdowns add up to the total, and the period can be changed', async () => {
    await nav(page, 'Insights').click()
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Insights')
    const total = page.getByRole('heading', { name: 'Your share' }).locator('+ p')
    await expect(total).toHaveText(/₹[\d,]+\.\d\d/)
    const totalPaise = paise(await total.innerText())
    expect(totalPaise).toBeGreaterThan(0)

    const categories = page.getByRole('region', { name: 'By category' }).getByRole('listitem')
    await expect(categories).toHaveCount(6)
    let categorySum = 0
    for (const row of await categories.all()) categorySum += paise(await row.innerText())
    expect(categorySum).toBe(totalPaise)

    const circles = page.getByRole('region', { name: 'By circle' })
    let circleSum = 0
    for (const amount of await circles.getByText(/₹[\d,]+\.\d\d/).all()) circleSum += paise(await amount.innerText())
    expect(circleSum).toBe(totalPaise)

    // The month chart: one focusable, named bar per month, whose amounts also add up.
    const bars = page.getByRole('region', { name: 'By month' }).getByRole('img')
    await expect(bars).toHaveCount(6)
    let monthSum = 0
    for (const bar of await bars.all()) monthSum += paise((await bar.getAttribute('aria-label')) ?? '')
    expect(monthSum).toBe(totalPaise)
    await bars.last().focus()
    await expect(bars.last()).toBeFocused()
    await shot(page, '01-insights')

    await page.getByText('Show these figures as a table').click()
    await expect(page.getByRole('table', { name: 'Your share for each month' }).getByRole('row')).toHaveCount(7)
    await shot(page, '02-insights-month-table')

    // One circle only: its figure equals that circle's row from before.
    await page.locator('label').filter({ hasText: /^Flat 4B$/ }).click()
    await expect(page.getByRole('region', { name: 'By circle' }).getByText(/₹[\d,]+\.\d\d/)).toHaveCount(1)
    const flatOnly = paise(await total.innerText())
    expect(flatOnly).toBeLessThan(totalPaise)
    expect(flatOnly).toBe(paise(await page.getByRole('region', { name: 'By circle' }).innerText()))
    await page.locator('label').filter({ hasText: /^All circles$/ }).click()

    await page.locator('label').filter({ hasText: /^Custom$/ }).click()
    await page.getByLabel('From').fill('2020-01-01')
    await expect(page.getByText('Choose a period of 24 months or less.')).toBeVisible()
    await page.locator('label').filter({ hasText: /^Last 6 months$/ }).click()
    await expect(total).toHaveText(new RegExp(`₹`))
  })

  await test.step('Download: a real file, UTF-8 with a byte-order mark, one row per share and per payment', async () => {
    // The download lives on the Account page; Insights points to it.
    await page.getByRole('link', { name: 'Download your data from your account' }).click()
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Your account')
    const [download] = await Promise.all([page.waitForEvent('download'), page.getByRole('button', { name: 'Download as CSV' }).click()])
    expect(download.suggestedFilename()).toMatch(/^barabar-export-\d{4}-\d{2}-\d{2}\.csv$/)
    const bytes = readFileSync(await download.path())
    expect([...bytes.subarray(0, 3)]).toEqual([0xef, 0xbb, 0xbf])
    const lines = bytes.subarray(3).toString('utf8').split('\r\n')
    expect(lines[0]).toBe('type,circle,date,description,category,paid_by,amount_minor,member,share_minor,split_type,note,recorded_at')
    // The seeded villa is split four ways: four rows, whose shares add up to the amount.
    const villa = lines.filter((line) => line.includes(',Villa for four nights,'))
    expect(villa).toHaveLength(4)
    expect(villa.map((line) => Number(line.split(',')[8])).reduce((a, b) => a + b, 0)).toBe(1840000)
    expect(lines.some((line) => line.startsWith('SETTLEMENT,Goa 2026,') && line.includes(',Rohit,200000,Asha Rao,200000,'))).toBe(true)
    await expect(page.getByText('Your data was downloaded')).toBeVisible()
  })

  await test.step('Repeating expenses: listed with their state; only your own can be changed', async () => {
    await openFlat(page)
    await page.getByRole('link', { name: 'Repeating expenses' }).click()
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Repeating expenses')
    const rent = page.getByRole('listitem').filter({ hasText: 'Rent' })
    await expect(rent).toContainText('₹24,000.00 · Monthly · Rohit Verma pays · split between 3')
    await expect(rent).toContainText('Active')
    // Rohit set the rent up, and Asha is not an admin of the flat.
    await expect(rent.getByRole('button')).toHaveCount(0)
    const cleaning = page.getByRole('listitem').filter({ hasText: 'Cleaning' })
    await expect(cleaning.getByRole('button', { name: 'Edit Cleaning' })).toBeVisible()
    await shot(page, '03-repeating-expenses')
  })

  const water = page.getByRole('listitem').filter({ hasText: WATER })
  await test.step('Add one that starts today: its first expense exists at once', async () => {
    await page.getByRole('button', { name: 'Add repeating expense' }).click()
    const dialog = page.getByRole('dialog', { name: 'Add repeating expense' })
    await dialog.getByLabel('What was it for?').fill(WATER)
    await dialog.getByLabel('Amount', { exact: true }).fill('90')
    await dialog.locator('label').filter({ hasText: /^Every week$/ }).click()
    await expect(dialog.getByText("Today's expense is added straight away.")).toBeVisible()
    await shot(page, '04-add-repeating-expense', false)
    await dialog.getByRole('button', { name: 'Add repeating expense' }).click()
    await expect(page.getByText('Repeating expense added')).toBeVisible()
    await expect(water).toContainText('₹90.00 · Weekly · you pay')
    await expect(water).toContainText('Next on')

    await openFlat(page)
    const row = page.getByRole('region', { name: 'Expenses' }).getByRole('button', { name: new RegExp(WATER) })
    await expect(row).toBeVisible()
    await shot(page, '05-circle-with-repeating-expense')
    await row.click()
    await expect(page.getByRole('dialog', { name: WATER }).getByText(/It was added automatically because it repeats\./)).toBeVisible()
    await page.keyboard.press('Escape')
  })

  await test.step('Pause, resume, edit and delete', async () => {
    await page.getByRole('link', { name: 'Repeating expenses' }).click()
    await water.getByRole('button', { name: `Pause ${WATER}` }).click()
    await expect(water).toContainText('Paused. Nothing is added until you resume it.')
    await water.getByRole('button', { name: `Resume ${WATER}` }).click()
    await expect(water).toContainText('Active')

    await water.getByRole('button', { name: `Edit ${WATER}` }).click()
    const edit = page.getByRole('dialog', { name: 'Edit repeating expense' })
    await expect(edit.getByLabel('Amount', { exact: true })).toHaveValue('90.00')
    await expect(edit.getByLabel('Starts on')).toHaveCount(0)
    await edit.getByLabel('Amount', { exact: true }).fill('120')
    await edit.getByRole('button', { name: 'Save changes' }).click()
    await expect(page.getByText('Repeating expense saved')).toBeVisible()
    await expect(water).toContainText('₹120.00 · Weekly')

    await water.getByRole('button', { name: `Delete ${WATER}` }).click()
    await page.getByRole('dialog', { name: `Delete "${WATER}"?` }).getByRole('button', { name: 'Delete repeating expense' }).click()
    await expect(page.getByText('Repeating expense deleted')).toBeVisible()
    await expect(water).toHaveCount(0)

    // The expense it created stays, at its original amount: edits and deletion affect the future only.
    await page.getByRole('link', { name: 'Flat 4B' }).click()
    const row = page.getByRole('region', { name: 'Expenses' }).getByRole('button', { name: new RegExp(WATER) })
    await expect(row).toContainText('You paid ₹90.00')
  })

  await test.step('The timeline tells the story in order', async () => {
    await page.getByRole('link', { name: 'Activity in this circle' }).click()
    for (const sentence of [
      `You set ${WATER}, ₹90.00 to repeat every week`,
      `${WATER}, ₹90.00 was added because it repeats`,
      `You paused the repeating expense ${WATER}, ₹90.00`,
      `You resumed the repeating expense ${WATER}, ₹90.00`,
      `You changed the repeating expense ${WATER}, ₹120.00`,
      `You deleted the repeating expense ${WATER}, ₹120.00`,
    ]) {
      await expect(page.getByText(sentence, { exact: true })).toBeVisible()
    }
    await shot(page, '06-activity-repeating')
  })

  await test.step('Phone width', async () => {
    // Let the confirmations from the steps above clear, so they are not in the pictures.
    if (SHOTS) await page.waitForTimeout(5500)
    await page.setViewportSize({ width: 390, height: 844 })
    await nav(page, 'Insights').click()
    await expect(page.getByRole('region', { name: 'By month' }).getByRole('img')).toHaveCount(6)
    // Nothing spills sideways.
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true)
    await shot(page, '07-insights-phone')
    await openFlat(page)
    await page.getByRole('link', { name: 'Repeating expenses' }).click()
    await expect(page.getByRole('listitem').filter({ hasText: 'Rent' })).toBeVisible()
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true)
    await shot(page, '08-repeating-expenses-phone')
  })
})
