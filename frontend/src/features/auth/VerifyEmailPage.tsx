import { useEffect, useRef, useState } from 'react'
import { Button } from '../../components/Button'
import { Skeleton } from '../../components/primitives'
import { useToast } from '../../components/Toast'
import { api } from '../../lib/api'
import { useAuth } from './AuthProvider'
import { takeTokenFromHash } from './formHelpers'
import { AuthLayout, FormError, Notice, TextLink } from './parts'

type Outcome = 'checking' | 'confirmed' | 'failed'

/** Reached from the emailed link. Confirms the address, then points the user onward. */
export function VerifyEmailPage() {
  const [token] = useState(takeTokenFromHash)
  const [outcome, setOutcome] = useState<Outcome>(token ? 'checking' : 'failed')
  const { status, reloadUser } = useAuth()
  const toast = useToast()
  const [resending, setResending] = useState(false)
  // The link is single-use, so the request must be sent exactly once even if effects re-run.
  const sent = useRef(false)

  useEffect(() => {
    if (!token || sent.current) return
    sent.current = true
    api
      .post<void>('/auth/verify-email', { token }, undefined, { auth: false })
      .then(() => setOutcome('confirmed'))
      .catch(() => setOutcome('failed'))
  }, [token])

  // If the user is signed in here, refresh their profile so the "confirm your email" banner goes away.
  useEffect(() => {
    if (outcome === 'confirmed' && status === 'authenticated') {
      void reloadUser().catch(() => {})
    }
  }, [outcome, status, reloadUser])

  async function resend() {
    setResending(true)
    try {
      await api.post<void>('/auth/resend-verification')
      toast.show('We sent a new link. Check your email.')
    } catch {
      toast.show("Couldn't send the email. Try again in a little while.")
    } finally {
      setResending(false)
    }
  }

  if (outcome === 'checking') {
    return (
      <AuthLayout title="Confirming your email…">
        <div role="status" aria-label="Confirming">
          <Skeleton className="h-12 w-full" />
        </div>
      </AuthLayout>
    )
  }

  if (outcome === 'confirmed') {
    return (
      <AuthLayout title="Email confirmed.">
        <Notice>Thanks. Your email address is confirmed.</Notice>
        <p className="text-sm">
          <TextLink to="/">{status === 'authenticated' ? 'Continue' : 'Log in'}</TextLink>
        </p>
      </AuthLayout>
    )
  }

  return (
    <AuthLayout title="This link can't be used.">
      <FormError>
        {token
          ? 'The confirmation link has expired or was already used.'
          : 'The confirmation link is incomplete. Open it again from the email.'}
      </FormError>
      {status === 'authenticated' ? (
        <Button variant="secondary" onClick={resend} loading={resending}>
          Send a new link
        </Button>
      ) : (
        <p className="text-sm text-ink-soft">
          <TextLink to="/login" state={{ from: '/' }}>
            Log in
          </TextLink>{' '}
          to send yourself a new link.
        </p>
      )}
    </AuthLayout>
  )
}
