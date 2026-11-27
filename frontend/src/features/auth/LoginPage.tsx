import { zodResolver } from '@hookform/resolvers/zod'
import { useState } from 'react'
import { useForm } from 'react-hook-form'
import { useLocation } from 'react-router-dom'
import { z } from 'zod'
import { Button } from '../../components/Button'
import { TextField } from '../../components/Field'
import { api } from '../../lib/api'
import { useAuth } from './AuthProvider'
import { GoogleButton } from './GoogleButton'
import { applyServerError } from './formHelpers'
import { AuthLayout, FormError, Notice, PasswordField, TextLink } from './parts'
import type { SignInResponse } from './session'

const schema = z.object({
  email: z.string().trim().min(1, 'Enter your email address.').email('Enter a valid email address.'),
  password: z.string().min(1, 'Enter your password.'),
})
type Values = z.infer<typeof schema>

export function LoginPage() {
  const { signIn } = useAuth()
  const location = useLocation()
  const notice = (location.state as { notice?: string } | null)?.notice
  const [formError, setFormError] = useState<string | null>(null)
  const {
    register,
    handleSubmit,
    setError,
    formState: { errors, isSubmitting },
  } = useForm<Values>({ resolver: zodResolver(schema) })

  // On success the AnonymousOnly guard sees the new session and navigates to where the visitor was heading.
  async function submit(values: Values) {
    setFormError(null)
    try {
      signIn(await api.post<SignInResponse>('/auth/login', values, undefined, { auth: false }))
    } catch (error) {
      setFormError(applyServerError(error, setError, ['email', 'password']))
    }
  }

  async function withGoogle(credential: string) {
    setFormError(null)
    try {
      signIn(await api.post<SignInResponse>('/auth/google', { credential }, undefined, { auth: false }))
    } catch (error) {
      setFormError(applyServerError(error, setError, []))
    }
  }

  return (
    <AuthLayout title="Welcome back." lede="Log in to see your circles.">
      {notice && <Notice>{notice}</Notice>}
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
        <PasswordField
          label="Password"
          autoComplete="current-password"
          error={errors.password?.message}
          {...register('password')}
        />
        <div className="-mt-1 text-sm">
          <TextLink to="/forgot-password">Forgot password?</TextLink>
        </div>
        <Button type="submit" loading={isSubmitting} fullWidth>
          Log in
        </Button>
      </form>
      <GoogleButton onCredential={withGoogle} />
      <p className="text-sm text-ink-soft">
        New to Barabar?{' '}
        <TextLink to="/register" state={location.state}>
          Create an account
        </TextLink>
      </p>
    </AuthLayout>
  )
}
