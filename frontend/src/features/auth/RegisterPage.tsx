import { zodResolver } from '@hookform/resolvers/zod'
import { useQuery } from '@tanstack/react-query'
import { useEffect, useState } from 'react'
import { useForm, useWatch } from 'react-hook-form'
import { useTranslation } from 'react-i18next'
import { useNavigate } from 'react-router'
import { ApiError } from '../../shared/api/ApiError'
import { Button, LinkButton } from '../../shared/ui/Button'
import { CheckboxField } from '../../shared/ui/CheckboxField'
import { FormMessage } from '../../shared/ui/FormMessage'
import { TextField } from '../../shared/ui/TextField'
import { applyServerFieldErrors, fieldMessage } from '../../shared/ui/formErrors'
import { AuthCard } from './AuthCard'
import { TermsLabel } from './TermsLabel'
import styles from '../../shared/ui/Card.module.css'
import { authApi } from './authApi'
import { listenForVerified } from './verifiedSignal'
import { GoogleButton } from './GoogleButton'
import { PasswordRules } from '../../shared/password/PasswordRules'
import { registerSchema, RULE_VALUES, type RegisterValues } from './schemas'

const STEP_ONE_FIELDS = ['email', 'password'] as const

export function RegisterPage() {
  const { t } = useTranslation()
  const [step, setStep] = useState<1 | 2>(1)
  const [sentTo, setSentTo] = useState<string | null>(null)
  const [failure, setFailure] = useState<ApiError | null>(null)
  const mode = useQuery({ queryKey: ['registration-mode'], queryFn: authApi.registrationMode, retry: false })
  const {
    register,
    handleSubmit,
    setError,
    trigger,
    control,
    formState: { errors, isSubmitting },
  } = useForm<RegisterValues>({
    resolver: zodResolver(registerSchema),
    defaultValues: { email: '', password: '', inviteCode: '', acceptTerms: false },
  })
  const password = useWatch({ control, name: 'password' })

  // If the mode could not be read, the invite field is shown: the server decides in the end.
  const mustHaveInvite = mode.data?.mode !== 'OPEN'

  async function next() {
    if (await trigger([...STEP_ONE_FIELDS])) setStep(2)
  }

  async function onSubmit(values: RegisterValues) {
    setFailure(null)
    try {
      await authApi.register({ ...values, email: values.email.trim(), inviteCode: values.inviteCode.trim() })
      setSentTo(values.email.trim())
    } catch (error) {
      if (!(error instanceof ApiError)) throw error
      const left = applyServerFieldErrors(error, setError, ['email', 'password', 'inviteCode', 'acceptTerms'])
      if (error.fieldErrors.some((f) => f.field === 'email' || f.field === 'password')) setStep(1)
      if (error.code === 'INVITE_INVALID') {
        setError('inviteCode', { type: 'server', message: error.message })
      } else if (error.fieldErrors.length === 0 || left.length > 0) {
        setFailure(error)
      }
    }
  }

  if (sentTo) return <CheckEmail email={sentTo} />

  if (mode.data?.mode === 'CLOSED') {
    return (
      <AuthCard title={t('register.closedTitle')}>
        <FormMessage kind="info">{t('register.closedText')}</FormMessage>
        <LinkButton to="/login" variant="ghost" small>
          {t('register.toLogin')}
        </LinkButton>
      </AuthCard>
    )
  }

  return (
    <AuthCard title={t('register.title')}>
      <p className={styles.steps}>{t('register.step', { current: step, total: 2 })}</p>
      {step === 1 ? <GoogleButton /> : null}
      {step === 1 ? <p className={styles.divider}>{t('auth.or')}</p> : null}
      <form
        noValidate
        onSubmit={(event) => {
          if (step === 1) {
            event.preventDefault() // Enter on the first step means "next", not "send"
            void next()
          } else {
            void handleSubmit(onSubmit)(event)
          }
        }}
      >
        <div style={{ display: step === 1 ? 'grid' : 'none', gap: '1rem' }}>
          <TextField
            label={t('field.email')}
            type="email"
            autoComplete="email"
            ltr
            error={fieldMessage(errors, 'email', t, RULE_VALUES)}
            {...register('email')}
          />
          <TextField
            label={t('field.newPassword')}
            type="password"
            autoComplete="new-password"
            ltr
            error={fieldMessage(errors, 'password', t, RULE_VALUES)}
            {...register('password')}
          />
          <PasswordRules value={password ?? ''} />
          <Button variant="primary" onClick={next}>
            {t('register.next')}
          </Button>
        </div>
        <div style={{ display: step === 2 ? 'grid' : 'none', gap: '1rem' }}>
          {mustHaveInvite ? (
            <TextField
              label={t('field.inviteCode')}
              autoComplete="off"
              ltr
              hint={t('register.inviteHint')}
              error={fieldMessage(errors, 'inviteCode', t, RULE_VALUES)}
              {...register('inviteCode')}
            />
          ) : null}
          <CheckboxField
            label={<TermsLabel />}
            error={fieldMessage(errors, 'acceptTerms', t, RULE_VALUES)}
            {...register('acceptTerms')}
          />
          {failure ? <FormMessage kind="error">{failure.message}</FormMessage> : null}
          <div className={styles.actions}>
            <Button variant="ghost" onClick={() => setStep(1)}>
              {t('register.back')}
            </Button>
            <Button type="submit" variant="primary" disabled={isSubmitting}>
              {isSubmitting ? t('auth.working') : t('register.submit')}
            </Button>
          </div>
        </div>
      </form>
      <div className={styles.links}>
        <LinkButton to="/login" variant="ghost" small>
          {t('register.toLogin')}
        </LinkButton>
      </div>
    </AuthCard>
  )
}

/** The same screen for a new address and for one that already has an account, so it reveals nothing. */
function CheckEmail({ email }: { email: string }) {
  const { t } = useTranslation()
  const navigate = useNavigate()
  const [again, setAgain] = useState<'idle' | 'sent' | 'failed'>('idle')
  // Confirmed in another tab of this browser: go to sign in without waiting for a click.
  useEffect(() => listenForVerified(() => navigate('/login', { state: { notice: 'verified' } })), [navigate])
  async function resend() {
    try {
      await authApi.resendVerification(email)
      setAgain('sent')
    } catch {
      setAgain('failed')
    }
  }
  return (
    <AuthCard title={t('checkEmail.title')} intro={t('checkEmail.text', { email })}>
      <p className={styles.intro}>{t('checkEmail.spam')}</p>
      {again === 'sent' ? <FormMessage kind="info">{t('login.resent')}</FormMessage> : null}
      {again === 'failed' ? <FormMessage kind="error">{t('error.generic')}</FormMessage> : null}
      <LinkButton to="/login" variant="primary">
        {t('checkEmail.confirmed')}
      </LinkButton>
      <p className={styles.intro}>{t('checkEmail.otherDevice')}</p>
      <Button variant="ghost" onClick={resend}>
        {t('login.resend')}
      </Button>
    </AuthCard>
  )
}
