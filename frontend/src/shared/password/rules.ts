import { z } from 'zod'

export const PASSWORD_MIN = 10
/** bcrypt reads only the first 72 bytes. A password is English only (one byte per character), so 72 characters. */
export const PASSWORD_MAX = 72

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

export const newPasswordSchema = z
  .string()
  .min(1, 'validation.required')
  .min(PASSWORD_MIN, 'validation.min-length')
  .refine((v) => /^[\x20-\x7E]*$/.test(v), 'validation.password-english')
  .refine((v) => v.length <= PASSWORD_MAX, 'validation.password-too-long')
  .refine((v) => PASSWORD_RULES.every((rule) => rule.test(v)), 'validation.password-weak')

/** Values for the password messages (the key says which one is used). */
export const RULE_VALUES = { min: PASSWORD_MIN, max: PASSWORD_MAX }
