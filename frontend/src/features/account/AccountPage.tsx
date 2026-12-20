import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { ApiError } from '../../shared/api/ApiError'
import { useAuth } from '../../shared/auth/AuthProvider'
import { setLanguage } from '../../shared/i18n'
import { Button } from '../../shared/ui/Button'
import { ConfirmDialog } from '../../shared/ui/ConfirmDialog'
import { FormMessage } from '../../shared/ui/FormMessage'
import { accountApi, ME_KEY } from './accountApi'
import { ChangePasswordForm } from './ChangePasswordForm'
import { DeleteAccount } from './DeleteAccount'
import styles from './AccountPage.module.css'

export function AccountPage() {
  const { t, i18n } = useTranslation()
  const { signOut } = useAuth()
  const queryClient = useQueryClient()
  const me = useQuery({ queryKey: ME_KEY, queryFn: accountApi.me })
  const [confirmingAll, setConfirmingAll] = useState(false)

  const saveLanguage = useMutation({
    mutationFn: accountApi.saveLanguage,
    onSuccess: (next) => queryClient.setQueryData(ME_KEY, next),
  })
  const everywhere = useMutation({
    mutationFn: accountApi.signOutEverywhere,
    onSuccess: async () => {
      await signOut('signedOutEverywhere')
    },
  })

  function pick(language: 'en' | 'ar') {
    setLanguage(language)
    saveLanguage.mutate(language) // the page is already in the new language; saving is for e-mails and new devices
  }

  return (
    <main className={styles.page}>
      <h1>{t('account.title')}</h1>

      {me.isPending ? <p aria-busy="true">{t('account.loading')}</p> : null}
      {me.isError ? (
        <FormMessage kind="error">
          {me.error instanceof ApiError ? me.error.message : t('error.generic')}
        </FormMessage>
      ) : null}

      {me.data ? (
        <>
          <section className={styles.section} aria-labelledby="profile-title">
            <h2 id="profile-title">{t('account.profile')}</h2>
            <dl className={styles.facts}>
              <dt>{t('account.email')}</dt>
              <dd dir="ltr">{me.data.email}</dd>
              <dt>{t('account.signInWith')}</dt>
              <dd>{t(me.data.hasPassword ? 'account.withPassword' : 'account.withGoogle')}</dd>
            </dl>
          </section>

          <section className={styles.section} aria-labelledby="language-title">
            <h2 id="language-title">{t('account.language')}</h2>
            <div className={styles.choices} role="group" aria-labelledby="language-title">
              <Button
                variant={i18n.language === 'en' ? 'secondary' : 'ghost'}
                aria-pressed={i18n.language === 'en'}
                onClick={() => pick('en')}
              >
                English
              </Button>
              <Button
                variant={i18n.language === 'ar' ? 'secondary' : 'ghost'}
                aria-pressed={i18n.language === 'ar'}
                onClick={() => pick('ar')}
              >
                العربية
              </Button>
            </div>
            <p className={styles.muted}>{t('account.languageNote')}</p>
          </section>

          <section className={styles.section} aria-labelledby="password-title">
            <h2 id="password-title">{t('account.passwordTitle')}</h2>
            {me.data.hasPassword ? <ChangePasswordForm /> : <p>{t('account.noPassword')}</p>}
          </section>

          <section className={styles.section} aria-labelledby="sessions-title">
            <h2 id="sessions-title">{t('account.sessionsTitle')}</h2>
            <p>{t('account.sessionsText')}</p>
            {everywhere.isError ? (
              <FormMessage kind="error">
                {everywhere.error instanceof ApiError ? everywhere.error.message : t('error.generic')}
              </FormMessage>
            ) : null}
            <div>
              <Button variant="ghost" onClick={() => setConfirmingAll(true)}>
                {t('account.signOutEverywhere')}
              </Button>
            </div>
            {confirmingAll ? (
              <ConfirmDialog
                title={t('account.signOutEverywhereTitle')}
                confirmLabel={t('account.signOutEverywhere')}
                cancelLabel={t('clip.cancel')}
                busy={everywhere.isPending}
                onConfirm={() => everywhere.mutate(undefined, { onSettled: () => setConfirmingAll(false) })}
                onCancel={() => setConfirmingAll(false)}
              >
                {t('account.signOutEverywhereText')}
              </ConfirmDialog>
            ) : null}
          </section>

          <DeleteAccount me={me.data} />
        </>
      ) : null}
    </main>
  )
}
