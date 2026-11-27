import { LoaderCircle } from 'lucide-react'
import type { ButtonHTMLAttributes, ReactNode } from 'react'
import { cn } from '../lib/cn'

export type ButtonVariant = 'primary' | 'secondary' | 'quiet' | 'destructive'

interface ButtonProps extends ButtonHTMLAttributes<HTMLButtonElement> {
  variant?: ButtonVariant
  /** Shows a spinner, sets aria-busy and blocks further clicks while a request is in flight. */
  loading?: boolean
  icon?: ReactNode
  fullWidth?: boolean
}

const variants: Record<ButtonVariant, string> = {
  primary: 'bg-accent text-surface hover:bg-accent-ink active:bg-accent-ink',
  secondary: 'bg-surface text-ink border border-line hover:bg-sunken active:bg-sunken',
  quiet: 'bg-transparent text-accent-ink hover:bg-accent-wash active:bg-accent-wash',
  destructive: 'bg-owe-wash text-owe hover:bg-owe hover:text-surface active:bg-owe active:text-surface',
}

export function Button({
  variant = 'primary',
  loading = false,
  icon,
  fullWidth = false,
  disabled,
  type = 'button',
  className,
  children,
  ...rest
}: ButtonProps) {
  return (
    <button
      type={type}
      disabled={disabled || loading}
      aria-busy={loading || undefined}
      className={cn(
        'inline-flex min-h-11 items-center justify-center gap-2 rounded-control px-4 text-sm font-semibold',
        'transition-colors duration-150 ease-out',
        'disabled:cursor-not-allowed disabled:opacity-55',
        fullWidth && 'w-full',
        variants[variant],
        className,
      )}
      {...rest}
    >
      {loading ? <LoaderCircle aria-hidden="true" className="size-4 animate-spin" /> : icon}
      {children}
    </button>
  )
}
