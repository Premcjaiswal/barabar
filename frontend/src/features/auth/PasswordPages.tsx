import { zodResolver } from '@hookform/resolvers/zod'
import { useState } from 'react'
import { useForm } from 'react-hook-form'
import { useNavigate } from 'react-router-dom'
import { z } from 'zod'
import { Button } from '../../components/Button'
import { TextField } from '../../components/Field'
import { api, ApiError } from '../../lib/api'
import { useAuth } from './AuthProvider'
import { applyServerError, passwordRule, takeTokenFromHash } from './formHelpers'
import { AuthLayout, FormError, Notice, PasswordField, TextLink } from './parts'

const forgotSchema = z.object({
  email: z.string().trim().min(1, 'Enter your email address.').email('Enter a valid email address.'),
})
type ForgotValues = z.infer<typeof forgotSchema>

/** Asks for a reset link. The answer is the same whether or not the address has an account. */
export function ForgotPasswordPage() {
  const [sentTo, setSentTo] = useState<string | null>(null)
  const [formError, setFormError] = useState<string | null>(null)
  const {
    register,
    handleSubmit,
    setError,
    formState: { errors, isSubmitting },
  } = useForm<ForgotValues>({ resolver: zodResolver(forgotSchema) })

  async function submit(values: ForgotValues) {
    setFormError(null)
    try {
      await api.post<void>('/auth/forgot-password', values, undefined, { auth: false })
      setSentTo(values.email)
    } catch (error) {
      setFormError(applyServerError(error, setError, ['email']))
    }
  }

  if (sentTo) {
    return (
      <AuthLayout title="Check your email.">
        <Notice>
          If <strong>{sentTo}</strong> has a Barabar account, we've sent a link to choose a new password. It works for
          30 minutes.
        </Notice>
        <p className="text-sm text-ink-soft">
          Nothing arrived? Check your spam folder, or{' '}
          <button
            type="button"
            className="rounded-sm font-semibold text-accent-ink underline underline-offset-4"
            onClick={() => setSentTo(null)}
          >
            try a different address
          </button>
          .
        </p>
        <p className="text-sm">
          <TextLink to="/login">Back to log in</TextLink>
        </p>
      </AuthLayout>
    )
  }

  return (
    <AuthLayout title="Forgot your password?" lede="Enter your email and we'll send you a link to choose a new one.">
      <form onSubmit={handleSubmit(submit)} noValidate className="flex flex-col gap-4">
        {formError && <FormError>{formError}</FormError>}
        <TextField
          label="Email"
          type="email"
          autoComplete="email"
          inputMode="email"
          error={errors.email?.message}
          {...register('email')}
        />
        <Button type="submit" loading={isSubmitting} fullWidth>
          Send reset link
        </Button>
      </form>
      <p className="text-sm">
        <TextLink to="/login">Back to log in</TextLink>
      </p>
    </AuthLayout>
  )
}

const resetSchema = z
  .object({ newPassword: passwordRule, confirm: z.string() })
  .refine((v) => v.newPassword === v.confirm, { path: ['confirm'], message: "The two passwords don't match." })
type ResetValues = z.infer<typeof resetSchema>

/** Reached from the emailed link. The token arrives in the URL fragment and is removed from the address bar. */
export function ResetPasswordPage() {
  // Read once, on first render; the fragment is cleared so the token does not linger in history.
  const [token] = useState(takeTokenFromHash)
  const [linkDead, setLinkDead] = useState(false)
  const [formError, setFormError] = useState<string | null>(null)
  const navigate = useNavigate()
  const { status, signOut } = useAuth()
  const {
    register,
    handleSubmit,
    setError,
    formState: { errors, isSubmitting },
  } = useForm<ResetValues>({ resolver: zodResolver(resetSchema) })

  async function submit(values: ResetValues) {
    setFormError(null)
    try {
      await api.post<void>('/auth/reset-password', { token, newPassword: values.newPassword }, undefined, {
        auth: false,
      })
      // The server ended every session; make this tab agree, then go to log in.
      if (status === 'authenticated') await signOut()
      navigate('/login', { replace: true, state: { notice: 'Password changed. Log in with your new password.' } })
    } catch (error) {
      if (error instanceof ApiError && error.code === 'TOKEN_UNUSABLE') {
        setLinkDead(true)
        return
      }
      setFormError(applyServerError(error, setError, ['newPassword']))
    }
  }

  if (!token || linkDead) {
    return (
      <AuthLayout title="This link can't be used.">
        <FormError>
          {token
            ? 'The reset link has expired or was already used.'
            : 'The reset link is incomplete. Open it again from the email, or ask for a new one.'}
        </FormError>
        <p className="text-sm">
          <TextLink to="/forgot-password">Send a new link</TextLink>
        </p>
      </AuthLayout>
    )
  }

  return (
    <AuthLayout title="Choose a new password." lede="You'll be signed out everywhere else.">
      <form onSubmit={handleSubmit(submit)} noValidate className="flex flex-col gap-4">
        {formError && <FormError>{formError}</FormError>}
        <PasswordField
          label="New password"
          autoComplete="new-password"
          hint="At least 10 characters."
          error={errors.newPassword?.message}
          {...register('newPassword')}
        />
        <PasswordField
          label="Repeat new password"
          autoComplete="new-password"
          error={errors.confirm?.message}
          {...register('confirm')}
        />
        <Button type="submit" loading={isSubmitting} fullWidth>
          Change password
        </Button>
      </form>
    </AuthLayout>
  )
}
