import { useId, useState } from 'react'
import { authInputClass } from './AuthCard.tsx'

/** A labelled password input with a button that shows or hides what was typed. */
export default function PasswordField({
  label,
  value,
  onChange,
  autoComplete,
  error,
}: {
  label: string
  value: string
  onChange: (value: string) => void
  autoComplete: 'current-password' | 'new-password'
  error?: string
}) {
  const id = useId()
  const [shown, setShown] = useState(false)

  return (
    <div className="text-sm font-medium text-slate-700">
      <label htmlFor={id}>{label}</label>
      <div className="relative">
        <input
          id={id}
          type={shown ? 'text' : 'password'}
          autoComplete={autoComplete}
          // A shown password is a text input: keep the browser from correcting or capitalising it.
          autoCapitalize="off"
          spellCheck={false}
          value={value}
          onChange={(e) => onChange(e.target.value)}
          aria-invalid={!!error}
          // Edge adds its own reveal button, which would sit next to ours.
          className={`${authInputClass} pr-16 [&::-ms-reveal]:hidden`}
        />
        <button
          type="button"
          onClick={() => setShown((current) => !current)}
          aria-label={`${shown ? 'Hide' : 'Show'}: ${label}`}
          aria-controls={id}
          className="absolute top-1 right-0 bottom-0 rounded-md px-3 text-xs font-medium text-blue-600 hover:underline"
        >
          {shown ? 'Hide' : 'Show'}
        </button>
      </div>
      {error && <span className="mt-1 block text-xs text-red-600">{error}</span>}
    </div>
  )
}
