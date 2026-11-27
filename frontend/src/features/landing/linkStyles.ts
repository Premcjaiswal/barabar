import { cn } from '../../lib/cn'

const base =
  'inline-flex min-h-11 items-center justify-center rounded-control px-4 text-sm font-semibold transition-colors duration-150'

/** Links that look like buttons, for calls to action that go to another page. */
export const primaryLink = cn(base, 'bg-accent text-surface hover:bg-accent-ink')
export const secondaryLink = cn(base, 'border border-line bg-surface text-ink hover:bg-sunken')
export const quietLink = cn(base, 'text-accent-ink hover:bg-accent-wash')
