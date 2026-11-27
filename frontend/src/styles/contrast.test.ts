/// <reference types="node" />
import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { describe, expect, it } from 'vitest'

// Reads the real token values so the check can never drift from the stylesheet.
const css = readFileSync(resolve(__dirname, 'index.css'), 'utf8')

function token(name: string): string {
  const match = css.match(new RegExp(`--color-${name}:\\s*(#[0-9a-fA-F]{6})`))
  if (!match) throw new Error(`Token --color-${name} not found`)
  return match[1]
}

function luminance(hex: string): number {
  const channel = (i: number) => {
    const c = parseInt(hex.slice(i, i + 2), 16) / 255
    return c <= 0.04045 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4
  }
  return 0.2126 * channel(1) + 0.7152 * channel(3) + 0.0722 * channel(5)
}

function contrast(foreground: string, background: string): number {
  const a = luminance(token(foreground))
  const b = luminance(token(background))
  return (Math.max(a, b) + 0.05) / (Math.min(a, b) + 0.05)
}

/** Every foreground/background pair the interface uses for text. */
const textPairs: Array<[string, string]> = [
  ['ink', 'paper'],
  ['ink', 'surface'],
  ['ink', 'sunken'],
  ['ink', 'accent-wash'],
  ['ink-soft', 'paper'],
  ['ink-soft', 'surface'],
  ['ink-soft', 'sunken'],
  ['accent-ink', 'paper'],
  ['accent-ink', 'surface'],
  ['accent-ink', 'accent-wash'],
  ['owed', 'paper'],
  ['owed', 'surface'],
  ['owed', 'owed-wash'],
  ['owe', 'paper'],
  ['owe', 'surface'],
  ['owe', 'owe-wash'],
  ['surface', 'accent'],
  ['surface', 'charcoal'],
  ['paper', 'charcoal'],
]

describe('design tokens meet WCAG AA', () => {
  it.each(textPairs)('%s on %s is at least 4.5:1', (foreground, background) => {
    expect(contrast(foreground, background)).toBeGreaterThanOrEqual(4.5)
  })

  it('the focus ring is at least 3:1 against paper and surface', () => {
    expect(contrast('accent', 'paper')).toBeGreaterThanOrEqual(3)
    expect(contrast('accent', 'surface')).toBeGreaterThanOrEqual(3)
  })
})
