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

const newPassword = z
  .string()
  .min(1, 'validation.required')
  .min(PASSWORD_MIN, 'validation.min-length')
  .refine((v) => utf8Bytes(v) <= PASSWORD_MAX_BYTES, 'validation.password-too-long')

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
