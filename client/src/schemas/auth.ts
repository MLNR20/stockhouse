import { z } from 'zod'

/** Response of POST /api/auth/login and /refresh. (/register issues none: the account waits for approval.) */
export const tokenResponseSchema = z.object({
  accessToken: z.string(),
  refreshToken: z.string(),
  tokenType: z.string(),
  expiresInSeconds: z.number(),
})

export type TokenResponse = z.infer<typeof tokenResponseSchema>

/** Login form validation. */
export const loginInputSchema = z.object({
  email: z.string().trim().pipe(z.email('Enter a valid email address')),
  password: z.string().min(1, 'Password is required'),
})

export type LoginInput = z.input<typeof loginInputSchema>

/** Sign-up form validation: the limits mirror RegisterRequest on the backend. */
export const registerInputSchema = z
  .object({
    firstName: z.string().trim().min(1, 'First name is required').max(100, 'First name must be 100 characters or fewer'),
    lastName: z.string().trim().min(1, 'Last name is required').max(100, 'Last name must be 100 characters or fewer'),
    email: z
      .string()
      .trim()
      .pipe(z.email('Enter a valid email address').max(256, 'Email must be 256 characters or fewer')),
    password: z
      .string()
      .min(8, 'Password must be 8 to 72 characters')
      .max(72, 'Password must be 8 to 72 characters')
      .refine((v) => v.trim() !== '', 'Password cannot be only spaces'),
    confirm: z.string(),
  })
  .refine((v) => v.password === v.confirm, { path: ['confirm'], message: 'The two passwords do not match' })

export type RegisterInput = z.input<typeof registerInputSchema>
