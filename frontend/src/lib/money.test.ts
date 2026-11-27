import { describe, expect, it } from 'vitest'
import { formatAmount, formatMoney, isPartialMoney, MAX_AMOUNT_MINOR, parseMoney } from './money'

describe('parseMoney', () => {
  it.each([
    ['0', 0],
    ['1', 100],
    ['1200', 120000],
    ['1,200', 120000],
    ['1,200.5', 120050],
    ['1,200.50', 120050],
    ['1,00,000.00', 10000000],
    ['.5', 50],
    ['0.05', 5],
    ['0.01', 1],
    ['12.', 1200],
    ['₹ 1,200.50', 120050],
    ['  42  ', 4200],
    ['007', 700],
  ])('parses %j as %i paise', (input, expected) => {
    expect(parseMoney(input)).toBe(expected)
  })

  it.each([
    [''],
    ['.'],
    ['abc'],
    ['12a'],
    ['-5'],
    ['1.234'],
    ['1.2.3'],
    ['1e3'],
    [',5'],
    ['+5'],
    ['0x10'],
  ])('rejects %j', (input) => {
    expect(parseMoney(input)).toBeNull()
  })

  it('avoids floating-point drift on values that are inexact in binary', () => {
    expect(parseMoney('0.1')).toBe(10)
    expect(parseMoney('0.29')).toBe(29)
    expect(parseMoney('1.15')).toBe(115)
    expect(parseMoney('4.35')).toBe(435)
    expect(parseMoney('1005.01')).toBe(100501)
  })

  it('accepts the maximum amount and rejects anything above it', () => {
    expect(parseMoney('10,00,00,000.00')).toBe(MAX_AMOUNT_MINOR)
    expect(parseMoney('100000000.01')).toBeNull()
    expect(parseMoney('9999999999')).toBeNull()
  })

  it('always returns an integer', () => {
    for (const text of ['19.99', '0.07', '123456.78', '33.33']) {
      expect(Number.isInteger(parseMoney(text))).toBe(true)
    }
  })
})

describe('isPartialMoney', () => {
  it('allows text that is still being typed', () => {
    for (const text of ['', '1', '1,', '1,2', '12.', '12.5', '12.50', '.', '.5']) {
      expect(isPartialMoney(text)).toBe(true)
    }
  })

  it('blocks text that can never be an amount', () => {
    for (const text of ['a', '1.234', '1..', '-1', '1 2', '₹1']) {
      expect(isPartialMoney(text)).toBe(false)
    }
  })
})

describe('formatAmount', () => {
  it.each([
    [0, '0.00'],
    [5, '0.05'],
    [100, '1.00'],
    [99999, '999.99'],
    [100000, '1,000.00'],
    [120050, '1,200.50'],
    [1000000, '10,000.00'],
    [10000000, '1,00,000.00'],
    [123456789, '12,34,567.89'],
    [MAX_AMOUNT_MINOR, '10,00,00,000.00'],
  ])('formats %i paise with Indian grouping as %s', (minor, expected) => {
    expect(formatAmount(minor)).toBe(expected)
  })

  it('round-trips through parseMoney', () => {
    for (const minor of [0, 1, 99, 100, 101, 120050, 10000000, 987654321, MAX_AMOUNT_MINOR]) {
      expect(parseMoney(formatAmount(minor))).toBe(minor)
    }
  })

  it('refuses fractional paise', () => {
    expect(() => formatAmount(10.5)).toThrow(RangeError)
    expect(() => formatAmount(Number.NaN)).toThrow(RangeError)
  })
})

describe('formatMoney', () => {
  it('adds the rupee symbol', () => {
    expect(formatMoney(120050)).toBe('₹1,200.50')
    expect(formatMoney(0)).toBe('₹0.00')
  })

  it('writes negatives with a true minus sign before the symbol', () => {
    expect(formatMoney(-31500)).toBe('−₹315.00')
  })

  it('can force or hide the sign', () => {
    expect(formatMoney(1618500, { sign: 'always' })).toBe('+₹16,185.00')
    expect(formatMoney(-161250, { sign: 'always' })).toBe('−₹1,612.50')
    expect(formatMoney(-161250, { sign: 'never' })).toBe('₹1,612.50')
    expect(formatMoney(0, { sign: 'always' })).toBe('₹0.00')
  })
})
