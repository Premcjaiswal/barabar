import { CircleAlert } from 'lucide-react'
import type { ReactNode } from 'react'
import { cn } from '../lib/cn'
import { formatMoney } from '../lib/money'
import { Button } from './Button'

/** A surface card: 1px hairline border, no shadow. */
export function Card({ className, children }: { className?: string; children: ReactNode }) {
  return <section className={cn('rounded-card border border-line bg-surface', className)}>{children}</section>
}

/** A grey placeholder shown while content loads. Give it a size with className. */
export function Skeleton({ className }: { className?: string }) {
  return <div aria-hidden="true" className={cn('animate-pulse rounded-md bg-sunken', className)} />
}

interface AmountProps {
  minor: number
  /**
   * 'balance' colours and signs the amount by direction (owed to you, or you owe) and is
   * for net positions. 'plain' is for neutral figures such as an expense total.
   */
  kind?: 'plain' | 'balance'
  className?: string
}

/** A rupee amount in tabular figures. Meaning is never carried by colour alone: balances also carry a sign. */
export function Amount({ minor, kind = 'plain', className }: AmountProps) {
  if (kind === 'plain') {
    return <span className={cn('tabular whitespace-nowrap', className)}>{formatMoney(minor)}</span>
  }
  const tone = minor > 0 ? 'text-owed' : minor < 0 ? 'text-owe' : 'text-ink-soft'
  return (
    <span className={cn('tabular whitespace-nowrap font-semibold', tone, className)}>
      {formatMoney(minor, { sign: 'always' })}
    </span>
  )
}

interface LedgerRowProps {
  label: ReactNode
  /** A second, quieter line under the label. */
  detail?: ReactNode
  /** Shown before the label, usually a Seal. */
  leading?: ReactNode
  /** The right-hand value, usually an Amount. */
  value: ReactNode
  /** Let a long label run onto a second line instead of cutting it short. For narrow columns. */
  wrap?: boolean
}

/** A ledger line: label on the left, value on the right, joined by a dotted leader. */
export function LedgerRow({ label, detail, leading, value, wrap = false }: LedgerRowProps) {
  return (
    <div className="flex items-center gap-3 py-3">
      {leading}
      <div className="min-w-0 flex-1">
        <div className="flex items-baseline gap-3">
          <div className={cn('min-w-0 text-base text-ink', wrap ? 'break-words' : 'truncate')}>{label}</div>
          <span aria-hidden="true" className="leader" />
          <div className="shrink-0 text-right">{value}</div>
        </div>
        {detail && <div className={cn('text-sm text-ink-soft', wrap ? 'break-words' : 'truncate')}>{detail}</div>}
      </div>
    </div>
  )
}

export type SealTone = 'clay' | 'sage' | 'sand' | 'rose'

const sealTones: Record<SealTone, string> = {
  clay: 'bg-accent-wash text-accent-ink',
  sage: 'bg-owed-wash text-owed',
  sand: 'bg-sunken text-ink',
  rose: 'bg-owe-wash text-owe',
}

interface SealProps {
  /** One or two letters, or an icon. */
  children: ReactNode
  tone?: SealTone
  size?: 'sm' | 'md'
  /** Dashed outline for a member who has not joined yet. */
  pending?: boolean
}

/** The round stamp that identifies a circle or a person. */
export function Seal({ children, tone = 'sand', size = 'md', pending = false }: SealProps) {
  return (
    <span
      aria-hidden="true"
      className={cn(
        'inline-flex shrink-0 items-center justify-center rounded-full font-semibold uppercase',
        size === 'md' ? 'size-10 text-sm' : 'size-8 text-xs',
        pending ? 'border border-dashed border-ink-soft bg-transparent text-ink-soft' : sealTones[tone],
      )}
    >
      {/* Letters are drawn by CSS, not as text: the seal is decoration, and real text here would
          count as part of the visible label of any button or link that contains it. */}
      {typeof children === 'string' ? <span data-text={children} className="before:content-[attr(data-text)]" /> : children}
    </span>
  )
}

interface EmptyStateProps {
  title: string
  children?: ReactNode
  /** A Button (or two) offering the next step. */
  action?: ReactNode
}

/** Shown where a list or page has nothing in it yet. Says what is missing and what to do next. */
export function EmptyState({ title, children, action }: EmptyStateProps) {
  return (
    <div className="flex flex-col items-start gap-3 rounded-card border border-dashed border-line px-6 py-8">
      <h2 className="text-2xl leading-8 text-ink">{title}</h2>
      {children && <p className="max-w-prose text-ink-soft">{children}</p>}
      {action && <div className="mt-1 flex flex-wrap gap-2">{action}</div>}
    </div>
  )
}

interface ErrorStateProps {
  title: string
  children?: ReactNode
  onRetry?: () => void
  retrying?: boolean
}

/** Shown in place of content that failed to load. */
export function ErrorState({ title, children, onRetry, retrying = false }: ErrorStateProps) {
  return (
    <div role="alert" className="flex items-start gap-3 rounded-card border border-owe/30 bg-owe-wash px-5 py-4">
      <CircleAlert aria-hidden="true" className="mt-0.5 size-5 shrink-0 text-owe" strokeWidth={1.5} />
      <div className="flex flex-1 flex-col items-start gap-2">
        <p className="font-semibold text-ink">{title}</p>
        {children && <p className="text-sm text-ink">{children}</p>}
        {onRetry && (
          <Button variant="secondary" onClick={onRetry} loading={retrying} className="mt-1">
            Try again
          </Button>
        )}
      </div>
    </div>
  )
}
