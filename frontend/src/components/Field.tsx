import { useId } from 'react'
import type { InputHTMLAttributes, ReactNode } from 'react'
import { cn } from '../lib/cn'

interface FieldShellProps {
  label: string
  hint?: string
  error?: string
  /** Rendered inside the input frame, before the text (for example the rupee symbol). */
  prefix?: ReactNode
  /** Rendered inside the input frame, after the text (for example a show-password button). */
  suffix?: ReactNode
}

export type TextFieldProps = FieldShellProps & Omit<InputHTMLAttributes<HTMLInputElement>, 'prefix'>

/**
 * A labelled text input. The label is always visible, and the hint and error are tied to
 * the input with aria-describedby so screen readers announce them.
 */
export function TextField({ label, hint, error, prefix, suffix, id, className, ...input }: TextFieldProps) {
  const generatedId = useId()
  const inputId = id ?? generatedId
  const hintId = hint ? `${inputId}-hint` : undefined
  const errorId = error ? `${inputId}-error` : undefined

  return (
    <div className={cn('flex flex-col gap-1.5', className)}>
      <label htmlFor={inputId} className="text-sm font-semibold text-ink">
        {label}
      </label>
      <div
        className={cn(
          'flex min-h-11 items-center gap-2 rounded-control border px-3',
          input.disabled ? 'bg-sunken' : 'bg-surface',
          'transition-colors duration-150 focus-within:outline-2 focus-within:outline-offset-2 focus-within:outline-accent',
          error ? 'border-owe' : 'border-line',
        )}
      >
        {prefix && (
          <span aria-hidden="true" className="text-ink-soft">
            {prefix}
          </span>
        )}
        <input
          id={inputId}
          aria-invalid={error ? true : undefined}
          // The error takes the hint's place on screen, so only one of the two is ever there to point at.
          aria-describedby={errorId ?? hintId}
          className="min-w-0 flex-1 bg-transparent py-2 text-base text-ink outline-none placeholder:text-ink-soft/70 disabled:cursor-not-allowed disabled:text-ink-soft"
          {...input}
        />
        {suffix}
      </div>
      {error ? (
        <p id={errorId} className="text-sm text-owe">
          {error}
        </p>
      ) : (
        hint && (
          <p id={hintId} className="text-sm text-ink-soft">
            {hint}
          </p>
        )
      )}
    </div>
  )
}
