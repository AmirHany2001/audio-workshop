import { z } from 'zod'
import { newPasswordSchema } from '../../shared/password/rules'

export const changePasswordSchema = z
  .object({
    currentPassword: z.string().min(1, 'validation.required'),
    newPassword: newPasswordSchema,
    confirm: z.string().min(1, 'validation.required'),
  })
  .refine((v) => v.newPassword === v.confirm, { path: ['confirm'], message: 'validation.mismatch' })
  .refine((v) => v.newPassword !== v.currentPassword, {
    path: ['newPassword'],
    message: 'validation.password-same',
  })

export type ChangePasswordValues = z.infer<typeof changePasswordSchema>
