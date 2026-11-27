import { useState } from 'react'
import { formatAmount, isPartialMoney, parseMoney } from '../lib/money'
import { TextField } from './Field'

interface MoneyFieldProps {
  label: string
  /** The amount in paise, or null when the field is empty or not yet a valid amount. */
  valueMinor: number | null
  onChange: (valueMinor: number | null) => void
  hint?: string
  error?: string
  disabled?: boolean
  name?: string
}

/**
 * An amount input that works in paise. It refuses keystrokes that can never form an amount
 * (letters, a third decimal), reports paise on every change, and tidies the text to
 * "1,200.50" when focus leaves.
 */
export function MoneyField({ label, valueMinor, onChange, hint, error, disabled, name }: MoneyFieldProps) {
  const [text, setText] = useState(valueMinor === null ? '' : formatAmount(valueMinor))
  const [lastReported, setLastReported] = useState(valueMinor)

  // The parent changed the value from outside (for example a form reset): show it.
  if (valueMinor !== lastReported) {
    setLastReported(valueMinor)
    setText(valueMinor === null ? '' : formatAmount(valueMinor))
  }

  function handleChange(next: string) {
    if (!isPartialMoney(next)) return
    setText(next)
    const parsed = parseMoney(next)
    setLastReported(parsed)
    onChange(parsed)
  }

  function handleBlur() {
    const parsed = parseMoney(text)
    if (parsed !== null) setText(formatAmount(parsed))
  }

  return (
    <TextField
      label={label}
      name={name}
      hint={hint}
      error={error}
      disabled={disabled}
      prefix="₹"
      inputMode="decimal"
      autoComplete="off"
      placeholder="0.00"
      className="tabular"
      value={text}
      onChange={(event) => handleChange(event.target.value)}
      onBlur={handleBlur}
    />
  )
}
