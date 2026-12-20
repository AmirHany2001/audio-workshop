import { z } from 'zod'

import {
  newPasswordSchema as newPassword,
  PASSWORD_MAX,
  PASSWORD_MIN,
  PASSWORD_RULES,
  RULE_VALUES,
} from '../../shared/password/rules'

export { PASSWORD_MAX, PASSWORD_MIN, PASSWORD_RULES, RULE_VALUES }

// The messages are translation keys: the form turns them into text in the current language.
const email = z
  .string()
  .trim()
  .min(1, 'validation.required')
  .max(254, 'validation.max-length')
  .refine((v) => v === '' || /^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(v), 'validation.email')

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
