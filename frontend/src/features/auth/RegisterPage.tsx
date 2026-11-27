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
import { applyServerError, passwordRule } from './formHelpers'
import { AuthLayout, FormError, PasswordField, TextLink } from './parts'
import type { SignInResponse } from './session'

const schema = z.object({
  name: z.string().trim().min(1, 'Enter your name.').max(80, 'Use 80 characters or fewer.'),
  email: z.string().trim().min(1, 'Enter your email address.').email('Enter a valid email address.'),
  password: passwordRule,
})
type Values = z.infer<typeof schema>

export function RegisterPage() {
  const { signIn } = useAuth()
  const location = useLocation()
  const [formError, setFormError] = useState<string | null>(null)
  const {
    register,
    handleSubmit,
    setError,
    formState: { errors, isSubmitting },
  } = useForm<Values>({ resolver: zodResolver(schema) })

  async function submit(values: Values) {
    setFormError(null)
    try {
      signIn(await api.post<SignInResponse>('/auth/register', values, undefined, { auth: false }))
    } catch (error) {
      setFormError(applyServerError(error, setError, ['name', 'email', 'password']))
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
    <AuthLayout title="Create your account." lede="It takes a minute. You can start a circle straight after.">
      <form onSubmit={handleSubmit(submit)} noValidate className="flex flex-col gap-4">
        {formError && <FormError>{formError}</FormError>}
        <TextField
          label="Your name"
          autoComplete="name"
          hint="This is how people in your circles will see you."
          error={errors.name?.message}
          {...register('name')}
        />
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
          autoComplete="new-password"
          hint="At least 10 characters. A few unrelated words work well."
          error={errors.password?.message}
          {...register('password')}
        />
        <Button type="submit" loading={isSubmitting} fullWidth>
          Create account
        </Button>
        <p className="text-sm text-ink-soft">
          By creating an account you agree to the <TextLink to="/terms">Terms of use</TextLink> and have read the{' '}
          <TextLink to="/privacy">Privacy policy</TextLink>.
        </p>
      </form>
      <GoogleButton onCredential={withGoogle} />
      <p className="text-sm text-ink-soft">
        Already have an account?{' '}
        <TextLink to="/login" state={location.state}>
          Log in
        </TextLink>
      </p>
    </AuthLayout>
  )
}
