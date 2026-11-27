import { useId } from 'react'
import { cn } from '../lib/cn'

interface ChoiceChipsProps<T extends string | number> {
  label: string
  options: ReadonlyArray<{ value: T; label: string }>
  value: T
  onChange: (value: T) => void
}

/**
 * Pick one of a few options, shown as chips. It is a radio group underneath, so it is
 * announced correctly and the arrow keys move between options.
 */
export function ChoiceChips<T extends string | number>({ label, options, value, onChange }: ChoiceChipsProps<T>) {
  const name = useId()
  return (
    <fieldset className="flex min-w-0 flex-col">
      <legend className="mb-1.5 text-sm font-semibold text-ink">{label}</legend>
      <div className="flex flex-wrap gap-2">
        {options.map((option) => {
          const selected = option.value === value
          return (
            <label
              key={option.value}
              className={cn(
                'inline-flex min-h-10 cursor-pointer items-center rounded-full border px-3.5 text-sm font-semibold transition-colors duration-150',
                'has-[:focus-visible]:outline-2 has-[:focus-visible]:outline-offset-2 has-[:focus-visible]:outline-accent',
                selected ? 'border-accent bg-accent text-surface' : 'border-line bg-surface text-ink hover:bg-sunken',
              )}
            >
              <input
                type="radio"
                name={name}
                checked={selected}
                onChange={() => onChange(option.value)}
                className="sr-only"
              />
              {option.label}
            </label>
          )
        })}
      </div>
    </fieldset>
  )
}
