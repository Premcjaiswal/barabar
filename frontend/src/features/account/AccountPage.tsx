import { BadgeCheck, Download, LogOut } from 'lucide-react'
import { useEffect, useState } from 'react'
import type { ReactNode } from 'react'
import { Link, Navigate, useLocation } from 'react-router-dom'
import { Button } from '../../components/Button'
import { TextField } from '../../components/Field'
import { Card } from '../../components/primitives'
import { useToast } from '../../components/Toast'
import { Wordmark } from '../../components/Wordmark'
import { api, ApiError } from '../../lib/api'
import { formatDate } from '../../lib/dates'
import { useAuth, useUser } from '../auth/AuthProvider'
import { FormError, Notice, PasswordField } from '../auth/parts'
import { messageOf } from '../circles/helpers'
import { accountApi, downloadExport, useGoogleEnabled } from './api'
import { DeleteAccountDialog } from './DeleteAccountDialog'

const textLink = 'rounded-sm font-semibold text-accent-ink underline underline-offset-4'

function Section({ id, title, children }: { id: string; title: string; children: ReactNode }) {
  return (
    <section aria-labelledby={id} className="flex flex-col gap-4">
      <h2 id={id} className="text-2xl leading-[30px]">
        {title}
      </h2>
      <Card className="flex flex-col gap-5 px-5 py-5 sm:px-6">{children}</Card>
    </section>
  )
}

/** The confirmation that a section saved, said aloud to screen readers as well. */
function Saved({ children }: { children: ReactNode }) {
  return (
    <span role="status" className="text-sm font-semibold text-owed">
      {children}
    </span>
  )
}

function ProfileSection() {
  const user = useUser()
  const { userChanged } = useAuth()
  const toast = useToast()
  const [name, setName] = useState(user.name)
  const [phone, setPhone] = useState(user.phone ?? '')
  const [errors, setErrors] = useState<{ name?: string; phone?: string; form?: string }>({})
  const [busy, setBusy] = useState(false)
  const [saved, setSaved] = useState(false)
  const [sending, setSending] = useState(false)

  const unchanged = name.trim() === user.name && phone.trim() === (user.phone ?? '')

  async function submit(event: React.FormEvent) {
    event.preventDefault()
    setSaved(false)
    if (name.trim() === '') {
      setErrors({ name: 'Enter your name.' })
      return
    }
    setErrors({})
    setBusy(true)
    try {
      const updated = await accountApi.update({ name, phone })
      userChanged(updated)
      setName(updated.name)
      setPhone(updated.phone ?? '')
      setSaved(true)
    } catch (error) {
      if (error instanceof ApiError && error.fieldErrors.length > 0) {
        setErrors({ name: error.fieldMessage('name'), phone: error.fieldMessage('phone') })
      } else {
        setErrors({ form: messageOf(error) })
      }
    } finally {
      setBusy(false)
    }
  }

  async function resend() {
    setSending(true)
    try {
      await api.post<void>('/auth/resend-verification')
      toast.show('Email sent. Check your inbox.')
    } catch {
      toast.show("Couldn't send the email. Try again in a little while.")
    } finally {
      setSending(false)
    }
  }

  return (
    <Section id="account-profile" title="Profile">
      <form onSubmit={submit} noValidate className="flex flex-col gap-4">
        {errors.form && <FormError>{errors.form}</FormError>}
        <TextField
          label="Your name"
          autoComplete="name"
          maxLength={80}
          value={name}
          onChange={(e) => {
            setName(e.target.value)
            setSaved(false)
          }}
          error={errors.name}
          hint="Used when you start or join a circle. Your name in a circle you are already in is changed on that circle's page."
        />
        <TextField
          label="Phone number (optional)"
          type="tel"
          autoComplete="tel"
          inputMode="tel"
          maxLength={24}
          value={phone}
          onChange={(e) => {
            setPhone(e.target.value)
            setSaved(false)
          }}
          error={errors.phone}
          hint="With the country code, like +919876543210. Nobody else can see it."
        />
        <div className="flex flex-wrap items-center gap-3">
          <Button type="submit" loading={busy} disabled={unchanged}>
            Save profile
          </Button>
          {saved && <Saved>Saved</Saved>}
        </div>
      </form>

      <div className="flex flex-col items-start gap-1.5 border-t border-line pt-5">
        <h3 className="text-sm font-semibold text-ink">Email</h3>
        <p className="break-all text-ink">{user.email}</p>
        {user.emailVerified ? (
          <p className="flex items-center gap-1.5 text-sm text-owed">
            <BadgeCheck aria-hidden="true" className="size-4" strokeWidth={1.75} />
            Confirmed
          </p>
        ) : (
          <>
            <p className="text-sm text-ink-soft">Not confirmed yet. Open the link we emailed you to confirm it.</p>
            <Button variant="secondary" onClick={() => void resend()} loading={sending}>
              Resend the email
            </Button>
          </>
        )}
        <p className="text-sm text-ink-soft">Other people in your circles see your name, never your email address.</p>
      </div>
    </Section>
  )
}

function SecuritySection() {
  const user = useUser()
  const { signOut, reloadUser } = useAuth()
  const googleEnabled = useGoogleEnabled()
  const [current, setCurrent] = useState('')
  const [next, setNext] = useState('')
  const [errors, setErrors] = useState<{ current?: string; next?: string; form?: string }>({})
  const [busy, setBusy] = useState(false)
  const [done, setDone] = useState<'changed' | 'set' | null>(null)
  const [leaving, setLeaving] = useState(false)

  async function submit(event: React.FormEvent) {
    event.preventDefault()
    setDone(null)
    const problems: typeof errors = {}
    if (user.hasPassword && current === '') problems.current = 'Enter your current password.'
    if (next.length < 10) problems.next = 'Use at least 10 characters.'
    setErrors(problems)
    if (problems.current || problems.next) return

    setBusy(true)
    const hadPassword = user.hasPassword
    try {
      await accountApi.changePassword({ newPassword: next, ...(hadPassword ? { currentPassword: current } : {}) })
      setCurrent('')
      setNext('')
      setDone(hadPassword ? 'changed' : 'set')
      // The account now has a password, which changes what this form asks for.
      if (!hadPassword) await reloadUser()
    } catch (error) {
      if (error instanceof ApiError && error.code === 'INVALID_CREDENTIALS') {
        setErrors({ current: error.message })
      } else if (error instanceof ApiError && error.fieldMessage('newPassword')) {
        setErrors({ next: error.fieldMessage('newPassword') })
      } else {
        setErrors({ form: messageOf(error) })
      }
    } finally {
      setBusy(false)
    }
  }

  async function logOut() {
    setLeaving(true)
    await signOut()
  }

  return (
    <Section id="account-security" title="Security">
      <form onSubmit={submit} noValidate className="flex flex-col gap-4">
        <h3 className="text-sm font-semibold text-ink">{user.hasPassword ? 'Change your password' : 'Set a password'}</h3>
        {!user.hasPassword && (
          <p className="text-sm text-ink-soft">
            You sign in with Google. Setting a password lets you sign in with your email address as well.
          </p>
        )}
        {errors.form && <FormError>{errors.form}</FormError>}
        {done && (
          <Notice>
            {done === 'changed'
              ? 'Password changed. Every other device has been signed out; this one stays signed in.'
              : 'Password set. You can now sign in with your email address and this password.'}
          </Notice>
        )}
        {user.hasPassword && (
          <PasswordField
            label="Current password"
            autoComplete="current-password"
            value={current}
            onChange={(e) => setCurrent(e.target.value)}
            error={errors.current}
          />
        )}
        <PasswordField
          label="New password"
          autoComplete="new-password"
          value={next}
          onChange={(e) => setNext(e.target.value)}
          error={errors.next}
          hint="At least 10 characters. A few unrelated words work well."
        />
        <div>
          <Button type="submit" loading={busy}>
            {user.hasPassword ? 'Change password' : 'Set password'}
          </Button>
        </div>
      </form>

      {googleEnabled && (
        <div className="flex flex-col gap-1 border-t border-line pt-5">
          <h3 className="text-sm font-semibold text-ink">Google sign-in</h3>
          <p className="text-sm text-ink-soft">
            {user.googleLinked
              ? 'Linked. You can sign in with the Google account for this email address.'
              : 'Not linked. Choose "Continue with Google" when you log in, with the Google account for this email address, to link it.'}
          </p>
        </div>
      )}

      <div className="flex flex-col items-start gap-2 border-t border-line pt-5">
        <h3 className="text-sm font-semibold text-ink">This device</h3>
        <Button
          variant="secondary"
          onClick={() => void logOut()}
          loading={leaving}
          icon={<LogOut aria-hidden="true" className="size-4" strokeWidth={1.5} />}
        >
          Log out
        </Button>
      </div>
    </Section>
  )
}

function DataSection() {
  const toast = useToast()
  const [downloading, setDownloading] = useState(false)

  async function download() {
    setDownloading(true)
    try {
      await downloadExport()
      toast.show('Your data was downloaded')
    } catch (error) {
      toast.show(messageOf(error))
    } finally {
      setDownloading(false)
    }
  }

  return (
    <Section id="account-data" title="Your data">
      <div className="flex flex-col items-start gap-3">
        <p className="max-w-prose text-ink-soft">
          Download every expense and payment in your circles as a CSV file, which opens in Excel or Google Sheets. It
          has one row for each person's share of each expense.
        </p>
        <Button
          variant="secondary"
          onClick={() => void download()}
          loading={downloading}
          icon={<Download aria-hidden="true" className="size-4" strokeWidth={1.5} />}
        >
          Download as CSV
        </Button>
      </div>
    </Section>
  )
}

/** The signed-in person's own account: profile, password, their data, the legal pages, and deleting it all. */
export function AccountPage() {
  const user = useUser()
  const [deleting, setDeleting] = useState(false)

  return (
    <div className="flex flex-col gap-10">
      <header className="flex flex-col gap-1">
        <h1 className="text-[28px] leading-[34px] lg:text-4xl lg:leading-[42px]">Your account</h1>
        <p className="text-ink-soft">With Barabar since {formatDate(user.createdAt)}.</p>
      </header>

      <ProfileSection />
      <SecuritySection />
      <DataSection />

      <Section id="account-legal" title="Legal">
        <ul className="flex flex-col gap-2">
          <li>
            <Link to="/privacy" className={textLink}>
              Privacy policy
            </Link>
          </li>
          <li>
            <Link to="/terms" className={textLink}>
              Terms of use
            </Link>
          </li>
        </ul>
      </Section>

      <section
        aria-labelledby="account-delete"
        className="flex flex-col items-start gap-3 rounded-card border border-owe/30 px-5 py-5 sm:px-6"
      >
        <h2 id="account-delete" className="text-2xl leading-[30px]">
          Delete your account
        </h2>
        <p className="max-w-prose text-ink-soft">
          Your personal details are erased and you can no longer sign in. Expenses you shared stay in your circles under
          the name "Deleted user", so other people's balances do not change. You will see exactly what is affected
          before anything happens.
        </p>
        <Button variant="destructive" onClick={() => setDeleting(true)}>
          Delete account
        </Button>
      </section>

      {deleting && <DeleteAccountDialog onClose={() => setDeleting(false)} />}
    </div>
  )
}

/** Where someone lands straight after deleting their account. Reachable no other way. */
export function GoodbyePage() {
  const location = useLocation()
  const { sessionEnded } = useAuth()
  const deleted = (location.state as { deleted?: boolean } | null)?.deleted === true

  // The server ended every session when it deleted the account; forget this one here too.
  useEffect(() => {
    if (deleted) sessionEnded()
  }, [deleted, sessionEnded])

  if (!deleted) return <Navigate to="/" replace />

  return (
    <div className="flex min-h-dvh flex-col bg-paper px-4 py-6 text-ink sm:px-6">
      <Wordmark />
      <main className="mx-auto flex w-full max-w-[560px] flex-1 flex-col items-start justify-center gap-4 pb-24">
        <h1 className="text-4xl leading-[1.15] sm:text-5xl">Your account is deleted.</h1>
        <p className="text-ink-soft">
          Your name, email address, phone number and password have been erased, and you are signed out everywhere. The
          expenses you shared remain in your circles under the name "Deleted user".
        </p>
        <p className="text-ink-soft">Thank you for using Barabar. You are welcome back any time.</p>
        <Link
          to="/"
          className="inline-flex min-h-11 items-center rounded-control bg-accent px-4 text-sm font-semibold text-surface transition-colors duration-150 hover:bg-accent-ink"
        >
          Go to the start page
        </Link>
      </main>
    </div>
  )
}
