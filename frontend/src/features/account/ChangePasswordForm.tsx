import { zodResolver } from '@hookform/resolvers/zod'
import { useState } from 'react'
import { useForm, useWatch } from 'react-hook-form'
import { useTranslation } from 'react-i18next'
import { ApiError } from '../../shared/api/ApiError'
import { useAuth } from '../../shared/auth/AuthProvider'
import { PasswordRules } from '../../shared/password/PasswordRules'
import { RULE_VALUES } from '../../shared/password/rules'
import { Button } from '../../shared/ui/Button'
import { FormMessage } from '../../shared/ui/FormMessage'
import { TextField } from '../../shared/ui/TextField'
import { applyServerFieldErrors, fieldMessage } from '../../shared/ui/formErrors'
import { accountApi } from './accountApi'
import { changePasswordSchema, type ChangePasswordValues } from './schemas'
import styles from './AccountPage.module.css'

/** Change the password while signed in. Every session ends afterwards (this device too), so the next step is a sign-in. */
export function ChangePasswordForm() {
  const { t } = useTranslation()
  const { signOut } = useAuth()
  const [failure, setFailure] = useState<ApiError | null>(null)
  const {
    register,
    handleSubmit,
    setError,
    control,
    formState: { errors, isSubmitting },
  } = useForm<ChangePasswordValues>({
    resolver: zodResolver(changePasswordSchema),
    defaultValues: { currentPassword: '', newPassword: '', confirm: '' },
  })
  const newPassword = useWatch({ control, name: 'newPassword' }) ?? ''

  async function onSubmit(values: ChangePasswordValues) {
    setFailure(null)
    try {
      await accountApi.changePassword(values.currentPassword, values.newPassword)
      await signOut('passwordChanged')
    } catch (error) {
      if (!(error instanceof ApiError)) throw error
      const left = applyServerFieldErrors(error, setError, ['newPassword'])
      if (error.fieldErrors.length === 0 || left.length > 0) setFailure(error)
    }
  }

  return (
    <form onSubmit={handleSubmit(onSubmit)} noValidate className={styles.form}>
      <TextField
        label={t('account.currentPassword')}
        type="password"
        autoComplete="current-password"
        ltr
        error={fieldMessage(errors, 'currentPassword', t, RULE_VALUES)}
        {...register('currentPassword')}
      />
      <TextField
        label={t('account.newPassword')}
        type="password"
        autoComplete="new-password"
        ltr
        error={fieldMessage(errors, 'newPassword', t, RULE_VALUES)}
        {...register('newPassword')}
      />
      <PasswordRules value={newPassword} />
      <TextField
        label={t('account.confirmNew')}
        type="password"
        autoComplete="new-password"
        ltr
        error={fieldMessage(errors, 'confirm', t, RULE_VALUES)}
        {...register('confirm')}
      />
      <p className={styles.muted}>{t('account.changeNote')}</p>
      {failure ? <FormMessage kind="error">{failure.message}</FormMessage> : null}
      <div>
        <Button type="submit" variant="secondary" disabled={isSubmitting}>
          {isSubmitting ? t('auth.working') : t('account.changeSubmit')}
        </Button>
      </div>
    </form>
  )
}
