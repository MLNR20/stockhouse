import { useState, type FormEvent } from 'react'
import axios from 'axios'
import { Link, Navigate, useLocation, useNavigate } from 'react-router-dom'
import { useAuth } from '../auth/useAuth.ts'
import AuthCard, { authButtonClass, authInputClass } from '../components/AuthCard.tsx'
import PasswordField from '../components/PasswordField.tsx'
import { loginInputSchema } from '../schemas/auth.ts'
import { apiErrorMessage } from '../utils/apiError.ts'

type FieldErrors = Partial<Record<'email' | 'password', string>>

export default function Login() {
  const { isAuthenticated, login } = useAuth()
  const navigate = useNavigate()
  const location = useLocation()
  const from = (location.state as { from?: string } | null)?.from ?? '/'

  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [fieldErrors, setFieldErrors] = useState<FieldErrors>({})
  const [formError, setFormError] = useState<string | null>(null)
  const [submitting, setSubmitting] = useState(false)

  if (isAuthenticated) return <Navigate to={from} replace />

  async function handleSubmit(event: FormEvent) {
    event.preventDefault()
    setFormError(null)

    const parsed = loginInputSchema.safeParse({ email, password })
    if (!parsed.success) {
      const errors: FieldErrors = {}
      for (const issue of parsed.error.issues) {
        const key = issue.path[0] as keyof FieldErrors
        errors[key] ??= issue.message
      }
      setFieldErrors(errors)
      return
    }
    setFieldErrors({})

    setSubmitting(true)
    try {
      await login(parsed.data.email, parsed.data.password)
      navigate(from, { replace: true })
    } catch (err) {
      const status = axios.isAxiosError(err) ? err.response?.status : undefined
      setFormError(
        status === 400 || status === 401
          ? 'Incorrect email or password.'
          : status === 403 || status === 429
            ? apiErrorMessage(err) // e.g. "Your account is waiting for an administrator's approval."
            : 'Could not reach the server. Please try again.',
      )
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <AuthCard title="Sign in" subtitle="Welcome back to Stockwise." onSubmit={handleSubmit}>
      {formError && (
        <p role="alert" className="rounded-md bg-red-50 px-3 py-2 text-sm text-red-700">
          {formError}
        </p>
      )}

      <label className="block text-sm font-medium text-slate-700">
        Email
        <input
          type="email"
          autoComplete="username"
          value={email}
          onChange={(e) => setEmail(e.target.value)}
          aria-invalid={!!fieldErrors.email}
          className={authInputClass}
        />
        {fieldErrors.email && <span className="mt-1 block text-xs text-red-600">{fieldErrors.email}</span>}
      </label>

      <PasswordField
        label="Password"
        autoComplete="current-password"
        value={password}
        onChange={setPassword}
        error={fieldErrors.password}
      />

      <button type="submit" disabled={submitting} className={authButtonClass}>
        {submitting ? 'Signing in…' : 'Sign in'}
      </button>

      <p className="text-center text-sm">
        <Link to="/forgot-password" className="font-medium text-blue-600 hover:underline">
          Forgot your password?
        </Link>
      </p>
      <p className="text-center text-sm text-slate-500">
        No account?{' '}
        <Link to="/register" className="font-medium text-blue-600 hover:underline">
          Create one
        </Link>
      </p>
    </AuthCard>
  )
}
