import { SeparatePage } from '../features/clips/separate/SeparatePage'
import type { RouteObject } from 'react-router'
import { ForgotPasswordPage } from '../features/auth/ForgotPasswordPage'
import { GoogleCallbackPage } from '../features/auth/GoogleCallbackPage'
import { LoginPage } from '../features/auth/LoginPage'
import { RegisterPage } from '../features/auth/RegisterPage'
import { ResetPasswordPage } from '../features/auth/ResetPasswordPage'
import { VerifyEmailPage } from '../features/auth/VerifyEmailPage'
import { AdminPage } from '../features/admin/AdminPage'
import { AccountPage } from '../features/account/AccountPage'
import { ClipsPage } from '../features/clips/ClipsPage'
import { EditPage } from '../features/clips/editor/EditPage'
import { MixPage } from '../features/clips/mix/MixPage'
import { VoiceoverPage } from '../features/voiceover/VoiceoverPage'
import { MelodyPage } from '../features/melody/MelodyPage'
import { LandingPage } from '../features/landing/LandingPage'
import { LegalPage } from '../features/legal/LegalPage'
import { RedirectIfSignedIn, RequireAuth } from '../shared/auth/guards'
import { Layout } from './Layout'
import { RequireAdmin } from './RequireAdmin'
import { NotFound } from './Pages'

/** The route table is a plain list so a test can mount it in a memory router. */
export const routes: RouteObject[] = [
  {
    element: <Layout />,
    children: [
      { index: true, element: <LandingPage /> },
      {
        element: <RedirectIfSignedIn />,
        children: [
          { path: 'login', element: <LoginPage /> },
          { path: 'register', element: <RegisterPage /> },
          { path: 'forgot-password', element: <ForgotPasswordPage /> },
        ],
      },
      { path: 'privacy', element: <LegalPage kind="privacy" /> },
      { path: 'terms', element: <LegalPage kind="terms" /> },
      { path: 'verify-email', element: <VerifyEmailPage /> },
      { path: 'reset-password', element: <ResetPasswordPage /> },
      { path: 'auth/callback', element: <GoogleCallbackPage /> },
      {
        element: <RequireAuth />,
        children: [
          { path: 'clips', element: <ClipsPage /> },
          { path: 'clips/:id/edit', element: <EditPage /> },
          { path: 'clips/:id/separate', element: <SeparatePage /> },
          { path: 'mix', element: <MixPage /> },
          { path: 'voiceover', element: <VoiceoverPage /> },
          { path: 'melody', element: <MelodyPage /> },
          { path: 'account', element: <AccountPage /> },
          { element: <RequireAdmin />, children: [{ path: 'admin', element: <AdminPage /> }] },
        ],
      },
      { path: '*', element: <NotFound /> },
    ],
  },
]
