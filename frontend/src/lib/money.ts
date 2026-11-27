/**
 * Money is always an integer number of paise ("minor units"). These two functions are the
 * only places where text and paise are converted. Nothing here uses floating-point
 * arithmetic on amounts: parsing works on digit strings.
 */

/** ₹10 crore, the largest amount the API accepts (docs/ARCHITECTURE.md 5.1). */
export const MAX_AMOUNT_MINOR = 10_000_000_000

const MONEY_PATTERN = /^(\d[\d,]*)?(?:\.(\d{0,2}))?$/

/**
 * Parses what a person typed ("1,200.50", "₹ 1200", ".5") into paise.
 * Returns null when the text is not a valid non-negative amount with at most two decimals,
 * or when it exceeds {@link MAX_AMOUNT_MINOR}.
 */
export function parseMoney(input: string): number | null {
  const text = input.replace(/[₹\s]/g, '')
  if (text === '' || text === '.') return null

  const match = MONEY_PATTERN.exec(text)
  if (!match) return null

  const rupeeDigits = (match[1] ?? '').replace(/,/g, '')
  const paiseDigits = (match[2] ?? '').padEnd(2, '0')
  if (rupeeDigits === '' && match[2] === undefined) return null
  if (rupeeDigits.length > 9) return null

  const minor = Number(rupeeDigits || '0') * 100 + Number(paiseDigits)
  return minor <= MAX_AMOUNT_MINOR ? minor : null
}

/** True while the text could still become a valid amount; used to filter keystrokes. */
export function isPartialMoney(input: string): boolean {
  return input === '' || MONEY_PATTERN.test(input)
}

function assertMinor(minor: number): void {
  if (!Number.isSafeInteger(minor)) {
    throw new RangeError(`Money must be a whole number of paise, got ${minor}`)
  }
}

/** Indian digit grouping: the last three digits, then groups of two (12,34,567). */
function groupIndian(digits: string): string {
  if (digits.length <= 3) return digits
  const head = digits.slice(0, -3)
  const tail = digits.slice(-3)
  return `${head.replace(/\B(?=(\d{2})+(?!\d))/g, ',')},${tail}`
}

/** Formats paise without a currency symbol, for inputs: 120050 -> "1,200.50". */
export function formatAmount(minor: number): string {
  assertMinor(minor)
  const abs = Math.abs(minor)
  const rupees = Math.trunc(abs / 100).toString()
  const paise = (abs % 100).toString().padStart(2, '0')
  return `${groupIndian(rupees)}.${paise}`
}

export type SignDisplay = 'auto' | 'always' | 'never'

/**
 * Formats paise for display: 120050 -> "₹1,200.50".
 * A negative amount is written with a true minus sign: "−₹315.00".
 */
export function formatMoney(minor: number, options: { sign?: SignDisplay } = {}): string {
  const body = `₹${formatAmount(minor)}`
  const sign = options.sign ?? 'auto'
  if (sign === 'never' || minor === 0) return body
  if (minor < 0) return `−${body}`
  return sign === 'always' ? `+${body}` : body
}
