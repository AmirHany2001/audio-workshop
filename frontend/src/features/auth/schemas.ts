import { z } from 'zod'

export const PASSWORD_MIN = 10
/** bcrypt reads only the first 72 bytes, so the server refuses more. An Arabic letter takes 2 bytes. */
export const PASSWORD_MAX_BYTES = 72

export const utf8Bytes = (value: string) => new TextEncoder().encode(value).length

// The messages are translation keys: the form turns them into text in the current language.
const email = z
  .string()
  .trim()
  .min(1, 'validation.required')
  .max(254, 'validation.max-length')
  .refine((v) => v === '' || /^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(v), 'validation.email')

/**
 * The rules for a NEW password, the same as the server's (length, bytes, and four kinds of character). The sign-up
 * page lists them and ticks each one as it is met, and the schema below uses the same list. Upper and lower mean
 * A-Z and a-z; anything that is not A-Z, a-z or 0-9 counts as special (a space, a symbol, an Arabic letter).
 */
export const PASSWORD_RULES = [
  { id: 'length', test: (v: string) => v.length >= PASSWORD_MIN },
  { id: 'upper', test: (v: string) => /[A-Z]/.test(v) },
  { id: 'lower', test: (v: string) => /[a-z]/.test(v) },
  { id: 'digit', test: (v: string) => /[0-9]/.test(v) },
  { id: 'special', test: (v: string) => /[^A-Za-z0-9]/.test(v) },
  { id: 'bytes', test: (v: string) => v.length > 0 && utf8Bytes(v) <= PASSWORD_MAX_BYTES },
] as const

const newPassword = z
  .string()
  .min(1, 'validation.required')
  .min(PASSWORD_MIN, 'validation.min-length')
  .refine((v) => utf8Bytes(v) <= PASSWORD_MAX_BYTES, 'validation.password-too-long')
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
export const RULE_VALUES = { min: PASSWORD_MIN, max: PASSWORD_MAX_BYTES }
