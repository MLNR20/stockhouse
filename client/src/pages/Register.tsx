import { useState, type FormEvent } from 'react'
import { Link, Navigate } from 'react-router-dom'
import { api } from '../api.ts'
import { useAuth } from '../auth/useAuth.ts'
import AuthCard, { authButtonClass, authInputClass } from '../components/AuthCard.tsx'
import PasswordField from '../components/PasswordField.tsx'
import { registerInputSchema, type RegisterInput } from '../schemas/auth.ts'
import { apiErrorMessage } from '../utils/apiError.ts'

type Field = keyof RegisterInput

const fields: { name: Field; label: string; type: string; autoComplete: string }[] = [
  { name: 'firstName', label: 'First name', type: 'text', autoComplete: 'given-name' },
  { name: 'lastName', label: 'Last name', type: 'text', autoComplete: 'family-name' },
  { name: 'email', label: 'Email', type: 'email', autoComplete: 'username' },
  { name: 'password', label: 'Password', type: 'password', autoComplete: 'new-password' },
  { name: 'confirm', label: 'Repeat the password', type: 'password', autoComplete: 'new-password' },
]

const emptyValues: RegisterInput = { firstName: '', lastName: '', email: '', password: '', confirm: '' }

/** Self-registration. The account cannot sign in until an administrator approves it, so no tokens come back. */
export default function Register() {
  const { isAuthenticated } = useAuth()
  const [values, setValues] = useState<RegisterInput>(emptyValues)
  const [fieldErrors, setFieldErrors] = useState<Partial<Record<Field, string>>>({})
  const [formError, setFormError] = useState<string | null>(null)
  const [done, setDone] = useState(false)
  const [submitting, setSubmitting] = useState(false)

  if (isAuthenticated) return <Navigate to="/" replace />

  async function submit(event: FormEvent) {
    event.preventDefault()
    setFormError(null)

    const parsed = registerInputSchema.safeParse(values)
    if (!parsed.success) {
      const errors: Partial<Record<Field, string>> = {}
      for (const issue of parsed.error.issues) {
        const key = issue.path[0] as Field
        errors[key] ??= issue.message
      }
      setFieldErrors(errors)
      return
    }
    setFieldErrors({})

    const { firstName, lastName, email, password } = parsed.data
    setSubmitting(true)
    try {
      await api.post('/api/auth/register', { firstName, lastName, email, password })
      setDone(true)
    } catch (err) {
      setFormError(apiErrorMessage(err)) // e.g. "Registration is closed..." or "Email already registered"
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <AuthCard title="Create an account" subtitle="An administrator approves it before you can sign in." onSubmit={submit}>
      {formError && (
        <p role="alert" className="rounded-md bg-red-50 px-3 py-2 text-sm text-red-700">
          {formError}
        </p>
      )}

      {done ? (
        <p role="status" className="rounded-md bg-green-50 px-3 py-2 text-sm text-green-800">
          Your account was created. You can sign in once an administrator approves it.
        </p>
      ) : (
        <>
          {fields.map(({ name, label, type, autoComplete }) => {
            const setValue = (value: string) => setValues((current) => ({ ...current, [name]: value }))
            return type === 'password' ? (
              <PasswordField
                key={name}
                label={label}
                autoComplete="new-password"
                value={values[name]}
                onChange={setValue}
                error={fieldErrors[name]}
              />
            ) : (
              <label key={name} className="block text-sm font-medium text-slate-700">
                {label}
                <input
                  type={type}
                  autoComplete={autoComplete}
                  value={values[name]}
                  onChange={(e) => setValue(e.target.value)}
                  aria-invalid={!!fieldErrors[name]}
                  className={authInputClass}
                />
                {fieldErrors[name] && <span className="mt-1 block text-xs text-red-600">{fieldErrors[name]}</span>}
              </label>
            )
          })}
          <button type="submit" disabled={submitting} className={authButtonClass}>
            {submitting ? 'Creating…' : 'Create account'}
          </button>
        </>
      )}

      <p className="text-center text-sm">
        <Link to="/login" className="font-medium text-blue-600 hover:underline">
          Back to sign in
        </Link>
      </p>
    </AuthCard>
  )
}
