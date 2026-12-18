import { zodResolver } from '@hookform/resolvers/zod'
import { useState } from 'react'
import { useForm } from 'react-hook-form'
import { useTranslation } from 'react-i18next'
import { ApiError } from '../../shared/api/ApiError'
import { Button, LinkButton } from '../../shared/ui/Button'
import { FormMessage } from '../../shared/ui/FormMessage'
import { TextField } from '../../shared/ui/TextField'
import { fieldMessage } from '../../shared/ui/formErrors'
import { AuthCard } from './AuthCard'
import styles from '../../shared/ui/Card.module.css'
import { authApi } from './authApi'
import { forgotSchema, RULE_VALUES, type ForgotValues } from './schemas'

export function ForgotPasswordPage() {
  const { t } = useTranslation()
  const [sent, setSent] = useState(false)
  const [failure, setFailure] = useState<string | null>(null)
  const {
    register,
    handleSubmit,
    formState: { errors, isSubmitting },
  } = useForm<ForgotValues>({ resolver: zodResolver(forgotSchema), defaultValues: { email: '' } })

  async function onSubmit(values: ForgotValues) {
    setFailure(null)
    try {
      await authApi.requestReset(values.email.trim())
      setSent(true) // the same answer whether or not the account exists
    } catch (error) {
      setFailure(error instanceof ApiError ? error.message : t('error.generic'))
    }
  }

  if (sent) {
    return (
      <AuthCard title={t('forgot.sentTitle')} intro={t('forgot.sentText')}>
        <LinkButton to="/login" variant="ghost" small>
          {t('register.toLogin')}
        </LinkButton>
      </AuthCard>
    )
  }
  return (
    <AuthCard title={t('forgot.title')} intro={t('forgot.intro')}>
      <form onSubmit={handleSubmit(onSubmit)} noValidate>
        <TextField
          label={t('field.email')}
          type="email"
          autoComplete="email"
          ltr
          error={fieldMessage(errors, 'email', t, RULE_VALUES)}
          {...register('email')}
        />
        {failure ? <FormMessage kind="error">{failure}</FormMessage> : null}
        <Button type="submit" variant="primary" disabled={isSubmitting}>
          {isSubmitting ? t('auth.working') : t('forgot.submit')}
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
