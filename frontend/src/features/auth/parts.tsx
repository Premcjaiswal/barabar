import { CircleAlert, CircleCheck, Eye, EyeOff } from 'lucide-react'
import { useState } from 'react'
import type { ReactNode } from 'react'
import { Link } from 'react-router-dom'
import type { LinkProps } from 'react-router-dom'
import { Wordmark } from '../../components/Wordmark'
import { TextField } from '../../components/Field'
import type { TextFieldProps } from '../../components/Field'

/** The page frame shared by every signed-out screen: wordmark, one column, and the legal links at the foot. */
export function AuthLayout({ title, lede, children }: { title: string; lede?: ReactNode; children: ReactNode }) {
  return (
    <div className="flex min-h-dvh flex-col bg-paper px-4 py-6 text-ink sm:px-6">
      <Wordmark />
      <main className="mx-auto flex w-full max-w-[440px] flex-1 flex-col justify-center gap-6 py-10">
        <header className="flex flex-col gap-2">
          <h1 className="text-[28px] leading-[34px] sm:text-4xl sm:leading-[42px]">{title}</h1>
          {lede && <p className="text-ink-soft">{lede}</p>}
        </header>
        {children}
      </main>
      <nav aria-label="Legal" className="mx-auto flex w-full max-w-[440px] gap-5 text-sm text-ink-soft">
        <Link to="/privacy" className="rounded-sm underline underline-offset-4 hover:text-ink">
          Privacy
        </Link>
        <Link to="/terms" className="rounded-sm underline underline-offset-4 hover:text-ink">
          Terms
        </Link>
      </nav>
    </div>
  )
}

/** A link in the accent colour, underlined so it does not rely on colour alone. */
export function TextLink(props: LinkProps) {
  return <Link {...props} className="rounded-sm font-semibold text-accent-ink underline underline-offset-4" />
}

export function FormError({ children }: { children: ReactNode }) {
  return (
    <div role="alert" className="flex items-start gap-2.5 rounded-control border border-owe/30 bg-owe-wash px-3.5 py-3 text-sm text-ink">
      <CircleAlert aria-hidden="true" className="mt-0.5 size-4 shrink-0 text-owe" strokeWidth={1.75} />
      <span>{children}</span>
    </div>
  )
}

export function Notice({ children }: { children: ReactNode }) {
  return (
    <div role="status" className="flex items-start gap-2.5 rounded-control border border-owed/25 bg-owed-wash px-3.5 py-3 text-sm text-ink">
      <CircleCheck aria-hidden="true" className="mt-0.5 size-4 shrink-0 text-owed" strokeWidth={1.75} />
      <span>{children}</span>
    </div>
  )
}

/** A password input with a show/hide button. */
export function PasswordField(props: Omit<TextFieldProps, 'type' | 'suffix'>) {
  const [visible, setVisible] = useState(false)
  const Icon = visible ? EyeOff : Eye
  return (
    <TextField
      {...props}
      type={visible ? 'text' : 'password'}
      suffix={
        <button
          type="button"
          onClick={() => setVisible((v) => !v)}
          aria-label={visible ? 'Hide password' : 'Show password'}
          aria-pressed={visible}
          className="-mr-1.5 inline-flex size-9 shrink-0 items-center justify-center rounded-full text-ink-soft hover:bg-sunken hover:text-ink"
        >
          <Icon aria-hidden="true" className="size-[18px]" strokeWidth={1.5} />
        </button>
      }
    />
  )
}
