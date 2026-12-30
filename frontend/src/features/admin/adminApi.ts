import { apiFetch } from '../../shared/api/client'

export type AdminUser = {
  id: number
  email: string
  role: 'USER' | 'ADMIN'
  /** What counts now: a suspension that has run out already reads ACTIVE. */
  status: 'ACTIVE' | 'SUSPENDED' | 'BANNED'
  suspendedUntil: string | null
  hasPassword: boolean
  hasGoogle: boolean
  emailVerified: boolean
  createdAt: string
  lastActiveAt: string | null
  clipCount: number
  usedBytes: number
  /** null = the default applies to this account. */
  maxClipsOverride: number | null
  maxStorageMbOverride: number | null
  dailySplitsOverride: number | null
  dailyCharsOverride: number | null
  dailyMelodiesOverride: number | null
}

export type LimitDefaults = {
  maxClips: number
  maxStorageMb: number
  dailySplits: number
  dailyChars: number
  dailyMelodies: number
}
export type Limits = {
  maxClips: number | null
  maxStorageMb: number | null
  dailySplits: number | null
  dailyChars: number | null
  dailyMelodies: number | null
}

export type Page<T> = { items: T[]; page: number; size: number; total: number }
export type UserPage = Page<AdminUser> & { defaults: LimitDefaults }

export type Invite = {
  id: number
  note: string | null
  maxUses: number
  usedCount: number
  expiresAt: string | null
  revokedAt: string | null
  createdAt: string
  state: 'ACTIVE' | 'REVOKED' | 'EXPIRED' | 'USED_UP'
  usedBy: string[]
}

export type CreatedInvite = { code: string; maxUses: number; expiresAt: string | null }
export type Ban = { id: number; email: string; reason: string | null; createdAt: string }
export type AuditLine = {
  id: number
  action: string
  targetUserId: number | null
  targetEmail: string | null
  reason: string | null
  createdAt: string
  adminEmail: string | null
}

export const PAGE_SIZE = 20

const optional = (text: string) => (text.trim() === '' ? undefined : text.trim())

export const adminApi = {
  users: (q: string, page: number) =>
    apiFetch<UserPage>(`/admin/users?q=${encodeURIComponent(q)}&page=${page}&size=${PAGE_SIZE}`),
  setLimits: (id: number, limits: Limits) =>
    apiFetch(`/admin/users/${id}/limits`, { method: 'POST', body: limits }),
  sendPasswordLink: (id: number) => apiFetch(`/admin/users/${id}/password-reset`, { method: 'POST' }),
  sendConfirmation: (id: number) => apiFetch(`/admin/users/${id}/verification-email`, { method: 'POST' }),
  suspend: (id: number, days: number, reason: string) =>
    apiFetch(`/admin/users/${id}/suspend`, { method: 'POST', body: { days, reason: optional(reason) } }),
  unsuspend: (id: number) => apiFetch(`/admin/users/${id}/unsuspend`, { method: 'POST' }),
  deleteUser: (id: number, confirmEmail: string, reason: string) =>
    apiFetch(`/admin/users/${id}`, { method: 'DELETE', body: { confirmEmail, reason: optional(reason) } }),

  bans: () => apiFetch<Ban[]>('/admin/bans'),
  ban: (email: string, reason: string) =>
    apiFetch('/admin/bans', { method: 'POST', body: { email: email.trim(), reason: optional(reason) } }),
  unban: (id: number) => apiFetch(`/admin/bans/${id}/remove`, { method: 'POST' }),

  invites: () => apiFetch<Invite[]>('/admin/invite-codes'),
  createInvite: (maxUses: number, expiresInDays: number | undefined, note: string) =>
    apiFetch<CreatedInvite>('/admin/invite-codes', {
      method: 'POST',
      body: { maxUses, expiresInDays, note: optional(note) },
    }),
  revokeInvite: (id: number) => apiFetch(`/admin/invite-codes/${id}/revoke`, { method: 'POST' }),

  audit: (page: number) => apiFetch<Page<AuditLine>>(`/admin/audit?page=${page}&size=${PAGE_SIZE}`),
}
