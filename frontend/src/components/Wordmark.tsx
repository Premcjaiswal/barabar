import { Link } from 'react-router-dom'

/** The Barabar mark: an equals sign in a seal, beside the name. Links to the start page. */
export function Wordmark() {
  return (
    <Link to="/" className="inline-flex items-center gap-2.5 self-start rounded-control" aria-label="Barabar, home">
      <span aria-hidden="true" className="flex size-8 flex-col items-center justify-center gap-[5px] rounded-full bg-accent">
        <span className="h-[2.5px] w-3.5 rounded-full bg-surface" />
        <span className="h-[2.5px] w-3.5 rounded-full bg-surface" />
      </span>
      <span className="font-display text-[28px] leading-none text-ink">barabar</span>
    </Link>
  )
}
