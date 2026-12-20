import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { ApiError } from '../../shared/api/ApiError'
import { useAuth } from '../../shared/auth/AuthProvider'
import { Button } from '../../shared/ui/Button'
import { ConfirmDialog } from '../../shared/ui/ConfirmDialog'
import { FormMessage } from '../../shared/ui/FormMessage'
import { accountApi, type Me } from './accountApi'
import styles from './AccountPage.module.css'

type Step = 'closed' | 'warn' | 'confirm'

/**
 * Deleting the account asks twice: first a warning that says what goes, then the confirmation. A password account
 * types its password; a Google-only account types its e-mail address, shown here ready to copy.
 */
export function DeleteAccount({ me }: { me: Me }) {
  const { t } = useTranslation()
  const { signOut } = useAuth()
  const [step, setStep] = useState<Step>('closed')
  const [text, setText] = useState('')
  const [busy, setBusy] = useState(false)
  const [problem, setProblem] = useState<string | null>(null)
  const [copied, setCopied] = useState(false)

  function close() {
    setStep('closed')
    setText('')
    setProblem(null)
    setCopied(false)
  }

  async function confirm() {
    setBusy(true)
    setProblem(null)
    try {
      await accountApi.deleteAccount(text)
      await signOut('accountDeleted')
    } catch (error) {
      setProblem(error instanceof ApiError ? error.message : t('error.generic'))
      setBusy(false)
    }
  }

  async function copyEmail() {
    try {
      await navigator.clipboard.writeText(me.email)
      setCopied(true)
    } catch {
      setCopied(false) // the address is on screen and can be selected by hand
    }
  }

  const ready = me.hasPassword ? text.length > 0 : text.trim().toLowerCase() === me.email.toLowerCase()

  return (
    <section className={`${styles.section} ${styles.danger}`} aria-labelledby="delete-title">
      <h2 id="delete-title">{t('account.delete.title')}</h2>
      <p>{t('account.delete.text')}</p>
      <div>
        <Button variant="ghost" className={styles.dangerButton} onClick={() => setStep('warn')}>
          {t('account.delete.start')}
        </Button>
      </div>

      {step === 'warn' ? (
        <ConfirmDialog
          title={t('account.delete.warnTitle')}
          confirmLabel={t('account.delete.continue')}
          cancelLabel={t('clip.cancel')}
          onConfirm={() => setStep('confirm')}
          onCancel={close}
        >
          <ul className={styles.list}>
            <li>{t('account.delete.itemClips')}</li>
            <li>{t('account.delete.itemAccount')}</li>
            <li>{t('account.delete.itemForever')}</li>
          </ul>
        </ConfirmDialog>
      ) : null}

      {step === 'confirm' ? (
        <ConfirmDialog
          title={t('account.delete.confirmTitle')}
          confirmLabel={busy ? t('auth.working') : t('account.delete.final')}
          cancelLabel={t('clip.cancel')}
          busy={busy || !ready}
          onConfirm={() => void confirm()}
          onCancel={close}
        >
          <div className={styles.confirmBody}>
            {me.hasPassword ? (
              <p>{t('account.delete.typePassword')}</p>
            ) : (
              <>
                <p>{t('account.delete.typeEmail')}</p>
                <p className={styles.emailRow}>
                  <code dir="ltr">{me.email}</code>
                  <Button variant="ghost" onClick={() => void copyEmail()}>
                    {copied ? t('account.delete.copied') : t('account.delete.copy')}
                  </Button>
                </p>
              </>
            )}
            <input
              className={styles.confirmInput}
              type={me.hasPassword ? 'password' : 'text'}
              dir="ltr"
              autoComplete={me.hasPassword ? 'current-password' : 'off'}
              aria-label={t(me.hasPassword ? 'account.delete.passwordLabel' : 'account.delete.emailLabel')}
              value={text}
              onChange={(event) => setText(event.target.value)}
            />
            {problem ? <FormMessage kind="error">{problem}</FormMessage> : null}
          </div>
        </ConfirmDialog>
      ) : null}
    </section>
  )
}
