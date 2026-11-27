import { Link, useRouteError } from 'react-router-dom'
import { Button } from '../components/Button'
import { Wordmark } from '../components/Wordmark'

const primaryLink =
  'inline-flex min-h-11 items-center rounded-control bg-accent px-4 text-sm font-semibold text-surface transition-colors duration-150 hover:bg-accent-ink'

function Frame({ title, children }: { title: string; children: React.ReactNode }) {
  return (
    <div className="flex min-h-dvh flex-col bg-paper px-4 py-6 text-ink sm:px-6">
      <Wordmark />
      <main className="mx-auto flex w-full max-w-[560px] flex-1 flex-col items-start justify-center gap-4 pb-24">
        <h1 className="text-4xl leading-[1.15] sm:text-5xl">{title}</h1>
        {children}
      </main>
    </div>
  )
}

const NOT_FOUND_TITLE = "This page isn't here."
const NOT_FOUND_TEXT = 'The link may be wrong or out of date, or you may not have access to what it points to.'

/** Any address the app does not know. It never says whether something exists but is private. */
export function NotFoundPage() {
  return (
    <Frame title={NOT_FOUND_TITLE}>
      <p className="text-ink-soft">{NOT_FOUND_TEXT}</p>
      <Link to="/" className={primaryLink}>
        Go to the start
      </Link>
    </Frame>
  )
}

/**
 * The same message for use inside the signed-in shell, for example a circle that does not
 * exist or that the user is not in. Both cases look identical on purpose.
 */
export function NotFoundContent() {
  return (
    <div className="flex flex-col items-start gap-4">
      <h1 className="text-[28px] leading-[34px] lg:text-4xl lg:leading-[42px]">{NOT_FOUND_TITLE}</h1>
      <p className="max-w-prose text-ink-soft">{NOT_FOUND_TEXT}</p>
      <Link to="/circles" className={primaryLink}>
        Go to your circles
      </Link>
    </div>
  )
}

/** Shown when a page crashes while rendering. Offers a reload, and logs the cause for developers. */
export function ErrorPage() {
  const error = useRouteError()
  console.error(error)

  return (
    <Frame title="Something went wrong.">
      <p className="text-ink-soft">
        That's our fault, not yours. Reloading usually fixes it. Anything you had already saved is safe.
      </p>
      <Button onClick={() => window.location.reload()}>Reload</Button>
    </Frame>
  )
}
