import { zodResolver } from '@hookform/resolvers/zod'
import { useEffect, useRef, useState } from 'react'
import { useForm } from 'react-hook-form'
import { useTranslation } from 'react-i18next'
import { useNavigate } from 'react-router'
import { ApiError } from '../../shared/api/ApiError'
import { renewSession } from '../../shared/api/client'
import { useAuth } from '../../shared/auth/AuthProvider'
import { Button, LinkButton } from '../../shared/ui/Button'
import { CheckboxField } from '../../shared/ui/CheckboxField'
import { FormMessage } from '../../shared/ui/FormMessage'
import { TextField } from '../../shared/ui/TextField'
import { fieldMessage } from '../../shared/ui/formErrors'
import { AuthCard } from './AuthCard'
import { TermsLabel } from './TermsLabel'
import styles from '../../shared/ui/Card.module.css'
import { authApi } from './authApi'
import { googleInviteSchema, RULE_VALUES, type GoogleInviteValues } from './schemas'

type Outcome = { kind: 'working' } | { kind: 'needs'; invite: boolean } | { kind: 'error'; code: string }

const KNOWN_ERRORS = [
  'GOOGLE_ACCESS_DENIED',
  'GOOGLE_LOGIN_FAILED',
  'GOOGLE_EMAIL_UNVERIFIED',
  'GOOGLE_LINK_CONFLICT',
  'ACCOUNT_SUSPENDED',
  'ACCOUNT_BANNED',
  'REGISTRATION_CLOSED',
]

/** Where Google sends the browser back to. The address carries a status or an error code, never a token. */
function readOutcome(): Outcome {
  const params = new URLSearchParams(window.location.search)
  const status = params.get('status')
  const error = params.get('error')
  if (status === 'invite_required') return { kind: 'needs', invite: true }
  if (status === 'terms_required') return { kind: 'needs', invite: false }
  if (status === 'ok') return { kind: 'working' }
  return { kind: 'error', code: error ?? 'GOOGLE_LOGIN_FAILED' }
}

export function GoogleCallbackPage() {
  const { t } = useTranslation()
  const { signIn } = useAuth()
  const navigate = useNavigate()
  const [outcome] = useState(readOutcome)
  const [failure, setFailure] = useState<string | null>(null)
  const started = useRef(false)
  const {
    register,
    handleSubmit,
    formState: { errors, isSubmitting },
  } = useForm<GoogleInviteValues>({
    resolver: zodResolver(googleInviteSchema),
    defaultValues: { inviteCode: '', acceptTerms: false },
  })

  useEffect(() => {
    window.history.replaceState(window.history.state, '', window.location.pathname)
    if (outcome.kind !== 'working' || started.current) return
    started.current = true
    void renewSession().then((token) => {
      if (token) {
        signIn(token)
        navigate('/clips', { replace: true })
      } else {
        setFailure(t('google.error.GOOGLE_LOGIN_FAILED'))
      }
    })
  }, [outcome, signIn, navigate, t])

  async function onSubmit(values: GoogleInviteValues) {
    setFailure(null)
    try {
      const token = await authApi.googleInvite({ ...values, inviteCode: values.inviteCode.trim() })
      signIn(token.accessToken)
      navigate('/clips', { replace: true })
    } catch (error) {
      setFailure(error instanceof ApiError ? error.message : t('error.generic'))
    }
  }

  if (outcome.kind === 'error') {
    const key = KNOWN_ERRORS.includes(outcome.code) ? outcome.code : 'GOOGLE_LOGIN_FAILED'
    return (
      <AuthCard title={t('google.title')}>
        <FormMessage kind="error">{t(`google.error.${key}`)}</FormMessage>
        <LinkButton to="/login" variant="ghost" small>
          {t('google.back')}
        </LinkButton>
      </AuthCard>
    )
  }
  if (outcome.kind === 'needs') {
    return (
      <AuthCard title={t('google.finishTitle')} intro={t('google.finishIntro')}>
        <form onSubmit={handleSubmit(onSubmit)} noValidate>
          {outcome.invite ? (
            <TextField
              label={t('field.inviteCode')}
              autoComplete="off"
              ltr
              error={fieldMessage(errors, 'inviteCode', t, RULE_VALUES)}
              {...register('inviteCode')}
            />
          ) : null}
          <CheckboxField
            label={<TermsLabel />}
            error={fieldMessage(errors, 'acceptTerms', t, RULE_VALUES)}
            {...register('acceptTerms')}
          />
          {failure ? <FormMessage kind="error">{failure}</FormMessage> : null}
          <Button type="submit" variant="primary" disabled={isSubmitting}>
            {isSubmitting ? t('auth.working') : t('google.finish')}
          </Button>
        </form>
        <div className={styles.links}>
          <LinkButton to="/login" variant="ghost" small>
            {t('google.back')}
          </LinkButton>
        </div>
      </AuthCard>
    )
  }
  return (
    <AuthCard title={t('google.title')}>
      {failure ? (
        <FormMessage kind="error">{failure}</FormMessage>
      ) : (
        <p role="status">{t('google.working')}</p>
      )}
    </AuthCard>
  )
}
