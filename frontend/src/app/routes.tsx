import type { RouteObject } from 'react-router'
import { ForgotPasswordPage } from '../features/auth/ForgotPasswordPage'
import { GoogleCallbackPage } from '../features/auth/GoogleCallbackPage'
import { LoginPage } from '../features/auth/LoginPage'
import { RegisterPage } from '../features/auth/RegisterPage'
import { ResetPasswordPage } from '../features/auth/ResetPasswordPage'
import { VerifyEmailPage } from '../features/auth/VerifyEmailPage'
import { ClipsPage } from '../features/clips/ClipsPage'
import { EditPage } from '../features/clips/editor/EditPage'
import { LandingPage } from '../features/landing/LandingPage'
import { RedirectIfSignedIn, RequireAuth } from '../shared/auth/guards'
import { Layout } from './Layout'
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
      { path: 'verify-email', element: <VerifyEmailPage /> },
      { path: 'reset-password', element: <ResetPasswordPage /> },
      { path: 'auth/callback', element: <GoogleCallbackPage /> },
      {
        element: <RequireAuth />,
        children: [
          { path: 'clips', element: <ClipsPage /> },
          { path: 'clips/:id/edit', element: <EditPage /> },
        ],
      },
      { path: '*', element: <NotFound /> },
    ],
  },
]
