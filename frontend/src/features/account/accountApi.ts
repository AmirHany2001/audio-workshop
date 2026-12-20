import { apiFetch } from '../../shared/api/client'

export type Me = {
  id: number
  email: string
  role: 'USER' | 'ADMIN'
  preferredLanguage: string
  emailVerified: boolean
  /** false for an account that only signs in with Google. */
  hasPassword: boolean
}

export const ME_KEY = ['me'] as const

export const accountApi = {
  me: () => apiFetch<Me>('/me'),
  saveLanguage: (preferredLanguage: 'en' | 'ar') =>
    apiFetch<Me>('/me', { method: 'PATCH', body: { preferredLanguage } }),
  changePassword: (currentPassword: string, newPassword: string) =>
    apiFetch('/me/password', { method: 'POST', body: { currentPassword, newPassword } }),
  signOutEverywhere: () => apiFetch('/me/logout-all', { method: 'POST' }),
  deleteAccount: (confirmation: string) => apiFetch('/me', { method: 'DELETE', body: { confirmation } }),
}
