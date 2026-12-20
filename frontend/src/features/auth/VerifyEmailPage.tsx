import { useEffect, useRef, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { ApiError } from '../../shared/api/ApiError'
import { LinkButton } from '../../shared/ui/Button'
import { FormMessage } from '../../shared/ui/FormMessage'
import { AuthCard } from './AuthCard'
import { authApi } from './authApi'
import { takeHashToken } from './hashToken'
import { announceVerified } from './verifiedSignal'

type State = { kind: 'working' } | { kind: 'done' } | { kind: 'failed'; message: string }

export function VerifyEmailPage() {
  const { t } = useTranslation()
  // Read once: the link is single use, and React runs effects twice in development.
  const [token] = useState(takeHashToken)
  const started = useRef(false)
  const [state, setState] = useState<State>(
    token ? { kind: 'working' } : { kind: 'failed', message: t('verify.missing') },
  )

  useEffect(() => {
    if (!token || started.current) return
    started.current = true
    authApi.verifyEmail(token).then(
      () => {
        setState({ kind: 'done' })
        announceVerified()
      },
      (error) =>
        setState({ kind: 'failed', message: error instanceof ApiError ? error.message : t('error.generic') }),
    )
  }, [token, t])

  return (
    <AuthCard title={t('verify.title')}>
      {state.kind === 'working' ? <p role="status">{t('verify.working')}</p> : null}
      {state.kind === 'done' ? (
        <>
          <FormMessage kind="info">{t('verify.done')}</FormMessage>
          <p>{t('verify.otherDevice')}</p>
          <LinkButton to="/login" variant="primary" state={{ notice: 'verified' }}>
            {t('nav.signIn')}
          </LinkButton>
        </>
      ) : null}
      {state.kind === 'failed' ? (
        <>
          <FormMessage kind="error">{state.message}</FormMessage>
          <p>{t('verify.failedHelp')}</p>
          <LinkButton to="/login" variant="secondary">
            {t('nav.signIn')}
          </LinkButton>
        </>
      ) : null}
    </AuthCard>
  )
}
