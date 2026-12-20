import { zodResolver } from '@hookform/resolvers/zod'
import { useState } from 'react'
import { useForm, useWatch } from 'react-hook-form'
import { useTranslation } from 'react-i18next'
import { useNavigate } from 'react-router'
import { ApiError } from '../../shared/api/ApiError'
import { Button, LinkButton } from '../../shared/ui/Button'
import { FormMessage } from '../../shared/ui/FormMessage'
import { TextField } from '../../shared/ui/TextField'
import { applyServerFieldErrors, fieldMessage } from '../../shared/ui/formErrors'
import { AuthCard } from './AuthCard'
import styles from '../../shared/ui/Card.module.css'
import { authApi } from './authApi'
import { takeHashToken } from './hashToken'
import { PasswordRules } from '../../shared/password/PasswordRules'
import { resetSchema, RULE_VALUES, type ResetValues } from './schemas'

export function ResetPasswordPage() {
  const { t } = useTranslation()
  const navigate = useNavigate()
  const [token] = useState(takeHashToken)
  const [failure, setFailure] = useState<ApiError | null>(null)
  const {
    register,
    handleSubmit,
    setError,
    control,
    formState: { errors, isSubmitting },
  } = useForm<ResetValues>({
    resolver: zodResolver(resetSchema),
    defaultValues: { newPassword: '', confirm: '' },
  })

  const newPassword = useWatch({ control, name: 'newPassword' }) ?? ''

  async function onSubmit(values: ResetValues) {
    if (!token) return
    setFailure(null)
    try {
      await authApi.confirmReset(token, values.newPassword)
      // Every session was ended by the reset, so the next step is a normal sign-in.
      navigate('/login', { replace: true, state: { notice: 'passwordReset' } })
    } catch (error) {
      if (!(error instanceof ApiError)) throw error
      const left = applyServerFieldErrors(error, setError, ['newPassword'])
      if (error.fieldErrors.length === 0 || left.length > 0) setFailure(error)
    }
  }

  if (!token || failure?.code === 'RESET_TOKEN_INVALID') {
    return (
      <AuthCard title={t('reset.title')}>
        <FormMessage kind="error">{failure?.message ?? t('reset.missing')}</FormMessage>
        <LinkButton to="/forgot-password" variant="ghost" small>
          {t('reset.askAgain')}
        </LinkButton>
      </AuthCard>
    )
  }
  return (
    <AuthCard title={t('reset.title')} intro={t('reset.intro')}>
      <form onSubmit={handleSubmit(onSubmit)} noValidate>
        <TextField
          label={t('field.newPassword')}
          type="password"
          autoComplete="new-password"
          ltr
          error={fieldMessage(errors, 'newPassword', t, RULE_VALUES)}
          {...register('newPassword')}
        />
        <PasswordRules value={newPassword} />
        <TextField
          label={t('field.confirmPassword')}
          type="password"
          autoComplete="new-password"
          ltr
          error={fieldMessage(errors, 'confirm', t, RULE_VALUES)}
          {...register('confirm')}
        />
        {failure ? <FormMessage kind="error">{failure.message}</FormMessage> : null}
        <Button type="submit" variant="primary" disabled={isSubmitting}>
          {isSubmitting ? t('auth.working') : t('reset.submit')}
        </Button>
      </form>
      <div className={styles.links}>
        <LinkButton to="/login" variant="ghost" small>
          {t('register.toLogin')}
        </LinkButton>
      </div>
    </AuthCard>
  )
}
