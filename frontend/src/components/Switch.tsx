import { useId } from 'react'
import { cn } from '../lib/cn'

interface SwitchProps {
  label: string
  /** One line under the label saying what the current position means. */
  description?: string
  checked: boolean
  onChange: (checked: boolean) => void
  /** True while the change is being saved; the switch cannot be flipped again until it is. */
  busy?: boolean
}

/** An on/off setting that takes effect immediately. The whole row is the control. */
export function Switch({ label, description, checked, onChange, busy = false }: SwitchProps) {
  const id = useId()
  return (
    <button
      type="button"
      role="switch"
      aria-checked={checked}
      aria-labelledby={`${id}-label`}
      aria-describedby={description ? `${id}-description` : undefined}
      aria-busy={busy || undefined}
      onClick={() => !busy && onChange(!checked)}
      className="flex min-h-11 w-full items-start justify-between gap-4 rounded-control text-left"
    >
      <span className="min-w-0">
        <span id={`${id}-label`} className="block text-sm font-semibold text-ink">
          {label}
        </span>
        {description && (
          <span id={`${id}-description`} className="mt-0.5 block text-sm text-ink-soft">
            {description}
          </span>
        )}
      </span>
      <span
        aria-hidden="true"
        className={cn(
          'mt-0.5 inline-flex h-6 w-11 shrink-0 items-center rounded-full border p-0.5 transition-colors duration-150',
          checked ? 'border-accent bg-accent' : 'border-ink-soft bg-sunken',
          busy && 'opacity-60',
        )}
      >
        <span
          className={cn(
            'size-[18px] rounded-full transition-transform duration-150',
            checked ? 'translate-x-5 bg-surface' : 'translate-x-0 bg-ink-soft',
          )}
        />
      </span>
    </button>
  )
}
