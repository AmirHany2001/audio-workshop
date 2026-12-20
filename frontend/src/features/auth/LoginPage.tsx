import { zodResolver } from '@hookform/resolvers/zod'
import { useState } from 'react'
import { useForm } from 'react-hook-form'
import { useTranslation } from 'react-i18next'
import { useLocation, useNavigate } from 'react-router'
import { ApiError } from '../../shared/api/ApiError'
import { useAuth } from '../../shared/auth/AuthProvider'
import { safeRedirect } from '../../shared/auth/safeRedirect'
import { Button, LinkButton } from '../../shared/ui/Button'
import { CheckboxField } from '../../shared/ui/CheckboxField'
import { FormMessage } from '../../shared/ui/FormMessage'
import { TextField } from '../../shared/ui/TextField'
import { applyServerFieldErrors, fieldMessage } from '../../shared/ui/formErrors'
import { AuthCard } from './AuthCard'
import styles from '../../shared/ui/Card.module.css'
import { authApi } from './authApi'
import { GoogleButton } from './GoogleButton'
import { loginSchema, RULE_VALUES, type LoginValues } from './schemas'
import { useCooldown } from './useCooldown'

type LocationState = {
  from?: unknown
  notice?: 'passwordReset' | 'verified' | 'passwordChanged' | 'accountDeleted' | 'signedOutEverywhere'
} | null

export function LoginPage() {
  const { t } = useTranslation()
  const { signIn } = useAuth()
  const navigate = useNavigate()
  const state = useLocation().state as LocationState
  const [failure, setFailure] = useState<ApiError | null>(null)
  const [resent, setResent] = useState(false)
  const cooldown = useCooldown()
  const {
    register,
    handleSubmit,
    setError,
    getValues,
    formState: { errors, isSubmitting },
  } = useForm<LoginValues>({
    resolver: zodResolver(loginSchema),
    defaultValues: { email: '', password: '', rememberMe: false },
  })

  async function onSubmit(values: LoginValues) {
    setFailure(null)
    setResent(false)
    try {
      const token = await authApi.login({ ...values, email: values.email.trim() })
      signIn(token.accessToken)
      navigate(safeRedirect(state?.from), { replace: true })
    } catch (error) {
      if (!(error instanceof ApiError)) throw error
      if (error.retryAfter) cooldown.start(error.retryAfter)
      const left = applyServerFieldErrors(error, setError, ['email', 'password'])
      if (error.fieldErrors.length === 0 || left.length > 0) setFailure(error)
    }
  }

  async function resend() {
    try {
      await authApi.resendVerification(getValues('email').trim())
      setResent(true)
    } catch (error) {
      if (error instanceof ApiError) setFailure(error)
    }
  }

  return (
    <AuthCard title={t('login.title')}>
      {state?.notice === 'passwordReset' ? (
        <FormMessage kind="info">{t('login.noticeReset')}</FormMessage>
      ) : null}
      {state?.notice === 'passwordChanged' ? (
        <FormMessage kind="info">{t('login.noticeChanged')}</FormMessage>
      ) : null}
      {state?.notice === 'accountDeleted' ? (
        <FormMessage kind="info">{t('login.noticeDeleted')}</FormMessage>
      ) : null}
      {state?.notice === 'signedOutEverywhere' ? (
        <FormMessage kind="info">{t('login.noticeEverywhere')}</FormMessage>
      ) : null}
      {state?.notice === 'verified' ? (
        <FormMessage kind="info">{t('login.noticeVerified')}</FormMessage>
      ) : null}
      <GoogleButton />
      <p className={styles.divider}>{t('auth.or')}</p>
      <form onSubmit={handleSubmit(onSubmit)} noValidate>
        <TextField
          label={t('field.email')}
          type="email"
          autoComplete="email"
          ltr
          error={fieldMessage(errors, 'email', t, RULE_VALUES)}
          {...register('email')}
        />
        <TextField
          label={t('field.password')}
          type="password"
          autoComplete="current-password"
          ltr
          error={fieldMessage(errors, 'password', t, RULE_VALUES)}
          {...register('password')}
        />
        <CheckboxField label={t('login.remember')} {...register('rememberMe')} />
        {failure ? (
          <FormMessage kind="error">
            {failure.message}
            {cooldown.seconds > 0 ? ` ${t('login.waitSeconds', { seconds: cooldown.seconds })}` : null}
          </FormMessage>
        ) : null}
        {failure?.code === 'EMAIL_NOT_VERIFIED' ? (
          <Button onClick={resend} variant="ghost">
            {t('login.resend')}
          </Button>
        ) : null}
        {resent ? <FormMessage kind="info">{t('login.resent')}</FormMessage> : null}
        <Button type="submit" variant="primary" disabled={isSubmitting || cooldown.seconds > 0}>
          {isSubmitting ? t('auth.working') : t('login.submit')}
        </Button>
      </form>
      <div className={styles.links}>
        <LinkButton to="/forgot-password" variant="ghost" small>
          {t('login.forgot')}
        </LinkButton>
        <LinkButton to="/register" variant="ghost" small>
          {t('login.toRegister')}
        </LinkButton>
      </div>
    </AuthCard>
  )
}
