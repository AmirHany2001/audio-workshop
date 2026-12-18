import { z } from 'zod'

export const PASSWORD_MIN = 10
/** bcrypt reads only the first 72 bytes. A password is English only (one byte per character), so 72 characters. */
export const PASSWORD_MAX = 72

// The messages are translation keys: the form turns them into text in the current language.
const email = z
  .string()
  .trim()
  .min(1, 'validation.required')
  .max(254, 'validation.max-length')
  .refine((v) => v === '' || /^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(v), 'validation.email')

/**
 * The rules for a NEW password, the same as the server's (length, bytes, and four kinds of character). The sign-up
 * page lists them and ticks each one as it is met, and the schema below uses the same list. Only English
 * letters, digits and symbols are allowed (printable ASCII), so a password never depends on the keyboard language.
 */
export const PASSWORD_RULES = [
  { id: 'english', test: (v: string) => v.length > 0 && /^[\x20-\x7E]*$/.test(v) },
  { id: 'length', test: (v: string) => v.length >= PASSWORD_MIN },
  { id: 'upper', test: (v: string) => /[A-Z]/.test(v) },
  { id: 'lower', test: (v: string) => /[a-z]/.test(v) },
  { id: 'digit', test: (v: string) => /[0-9]/.test(v) },
  { id: 'special', test: (v: string) => /[\x20-\x2F\x3A-\x40\x5B-\x60\x7B-\x7E]/.test(v) },
  { id: 'max', test: (v: string) => v.length > 0 && v.length <= PASSWORD_MAX },
] as const

const newPassword = z
  .string()
  .min(1, 'validation.required')
  .min(PASSWORD_MIN, 'validation.min-length')
  .refine((v) => /^[\x20-\x7E]*$/.test(v), 'validation.password-english')
  .refine((v) => v.length <= PASSWORD_MAX, 'validation.password-too-long')
  .refine((v) => PASSWORD_RULES.every((rule) => rule.test(v)), 'validation.password-weak')

export const loginSchema = z.object({
  email,
  password: z.string().min(1, 'validation.required'),
  rememberMe: z.boolean(),
})

export const registerSchema = z.object({
  email,
  password: newPassword,
  inviteCode: z.string().trim().max(100, 'validation.max-length'),
  acceptTerms: z.boolean().refine((v) => v, 'validation.consent-required'),
})

export const forgotSchema = z.object({ email })

export const resetSchema = z
  .object({ newPassword, confirm: z.string().min(1, 'validation.required') })
  .refine((v) => v.newPassword === v.confirm, { path: ['confirm'], message: 'validation.mismatch' })

export const googleInviteSchema = z.object({
  inviteCode: z.string().trim().max(100, 'validation.max-length'),
  acceptTerms: z.boolean().refine((v) => v, 'validation.consent-required'),
})

export type LoginValues = z.infer<typeof loginSchema>
export type RegisterValues = z.infer<typeof registerSchema>
export type ForgotValues = z.infer<typeof forgotSchema>
export type ResetValues = z.infer<typeof resetSchema>
export type GoogleInviteValues = z.infer<typeof googleInviteSchema>

/** Values for the messages above (the key says which one is used). */
export const RULE_VALUES = { min: PASSWORD_MIN, max: PASSWORD_MAX }
