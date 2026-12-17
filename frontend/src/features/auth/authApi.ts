import { apiFetch } from '../../shared/api/client'

export type TokenResponse = { accessToken: string; tokenType: string; expiresIn: number }
export type RegistrationMode = 'OPEN' | 'INVITE_ONLY' | 'CLOSED'

export const authApi = {
  login: (body: { email: string; password: string; rememberMe: boolean }) =>
    apiFetch<TokenResponse>('/auth/login', { method: 'POST', body, auth: false }),
  register: (body: { email: string; password: string; inviteCode: string; acceptTerms: boolean }) =>
    apiFetch<{ status: string }>('/auth/register', { method: 'POST', body, auth: false }),
  registrationMode: () => apiFetch<{ mode: RegistrationMode }>('/auth/registration-mode', { auth: false }),
  verifyEmail: (token: string) =>
    apiFetch('/auth/verify-email', { method: 'POST', body: { token }, auth: false }),
  resendVerification: (email: string) =>
    apiFetch('/auth/verify-email/resend', { method: 'POST', body: { email }, auth: false }),
  requestReset: (email: string) =>
    apiFetch('/auth/password-reset/request', { method: 'POST', body: { email }, auth: false }),
  confirmReset: (token: string, newPassword: string) =>
    apiFetch('/auth/password-reset/confirm', { method: 'POST', body: { token, newPassword }, auth: false }),
  googleInvite: (body: { inviteCode: string; acceptTerms: boolean }) =>
    apiFetch<TokenResponse>('/auth/google/invite', { method: 'POST', body, auth: false }),
}

export const GOOGLE_START_URL = '/api/v1/auth/oauth2/authorization/google'
