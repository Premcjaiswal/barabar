import { expect, test } from '@playwright/test'
import type { Page } from '@playwright/test'

/**
 * The web app as it is really served: the production build, behind Nginx, over HTTPS, under
 * the strict Content-Security-Policy. Run against the stack that deploy/rehearse.sh --keep
 * leaves running:
 *
 *   E2E_PROD_URL=https://localhost npm run e2e -- production-stack
 *
 * Skipped unless E2E_PROD_URL is set. The point is the policy: a page that works in
 * development can still be broken in production by a script, style or font the policy
 * refuses, and only a browser shows that.
 */

const BASE = process.env.E2E_PROD_URL
const run = Date.now().toString(36)
// A test value for this run's throwaway account only.
const PASSWORD = `prod-${run}-ledger`

test.skip(!BASE, 'Set E2E_PROD_URL to the address of a running production stack')
test.use({ baseURL: BASE, ignoreHTTPSErrors: true })

/** Collects everything the browser refused or failed to load. */
function watch(page: Page): string[] {
  const problems: string[] = []
  page.on('console', (message) => {
    // The browser reports a policy refusal on the console and nowhere else.
    if (/Content Security Policy|Refused to/i.test(message.text())) problems.push(`policy: ${message.text()}`)
  })
  page.on('pageerror', (error) => problems.push(`error: ${error.message}`))
  page.on('requestfailed', (request) => {
    // A request cancelled because the page moved on is not a failure.
    if (request.failure()?.errorText !== 'net::ERR_ABORTED') problems.push(`failed: ${request.url()}`)
  })
  page.on('response', (response) => {
    const url = response.url()
    if (response.status() >= 400 && !url.includes('/api/v1/auth/refresh')) {
      problems.push(`${response.status()}: ${url}`)
    }
  })
  return problems
}

test('every kind of page works under the production security policy', async ({ page }) => {
  const problems = watch(page)

  // Public pages. A signed-out visitor's silent session check is the one expected refusal.
  await page.goto('/')
  await expect(page.getByRole('heading', { level: 1 })).toBeVisible()
  const policy = await page.evaluate(async () => (await fetch('/')).headers.get('content-security-policy'))
  expect(policy).toContain("script-src 'self'")
  // The fonts are the brand; a refused font falls back silently, so check they really loaded.
  await page.evaluate(() => document.fonts.ready)
  const fonts = await page.evaluate(() => [...document.fonts].filter((f) => f.status === 'loaded').map((f) => f.family))
  expect(fonts.join(' ')).toMatch(/Instrument Serif/)
  expect(fonts.join(' ')).toMatch(/Hanken Grotesk/)

  for (const path of ['/privacy', '/terms', '/login']) {
    await page.goto(path)
    await expect(page.getByRole('heading', { level: 1 })).toBeVisible()
  }
  // The contact address is built into production pages only.
  await page.goto('/privacy')
  await expect(page.getByRole('link', { name: /@/ }).first()).toBeVisible()

  // Sign up and use the app: forms, a dialog (which injects styles), and data from the API.
  await page.goto('/register')
  await page.getByLabel('Your name').fill('Prod Check')
  await page.getByLabel('Email').fill(`prod.${run}@example.com`)
  await page.getByLabel('Password', { exact: true }).fill(PASSWORD)
  await page.getByRole('button', { name: 'Create account' }).click()
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Hello, Prod.')

  await page.getByRole('navigation', { name: 'Main' }).getByRole('link', { name: 'Circles' }).click()
  await page.getByRole('button', { name: 'New circle' }).click()
  const dialog = page.getByRole('dialog', { name: 'New circle' })
  await dialog.getByLabel('Name').fill(`Policy ${run}`)
  await dialog.getByRole('button', { name: 'Create circle' }).click()
  await expect(page.getByRole('heading', { level: 1 })).toHaveText(`Policy ${run}`)

  for (const name of ['Overview', 'Activity', 'Insights']) {
    await page.getByRole('navigation', { name: 'Main' }).getByRole('link', { name }).click()
    await expect(page.getByRole('heading', { level: 1 })).toBeVisible()
  }

  // A reload keeps the session: the refresh cookie works over HTTPS with its Secure flag.
  await page.reload()
  await expect(page.getByRole('heading', { level: 1 })).toBeVisible()
  await expect(page).not.toHaveURL(/login/)

  expect(problems, 'things the browser refused or failed to load').toEqual([])
})

test('the page cannot be put in a frame and the development gallery is absent', async ({ page, request }) => {
  const home = await request.get('/')
  expect(home.headers()['x-frame-options']).toBe('DENY')
  expect(home.headers()['strict-transport-security']).toContain('max-age=31536000')

  // The component gallery exists only in development builds: here its address is just an unknown page.
  await page.goto('/dev/components')
  await expect(page.getByText('Design tokens')).toHaveCount(0)
})
