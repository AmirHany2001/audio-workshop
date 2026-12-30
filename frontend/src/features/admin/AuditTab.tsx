import { useQuery } from '@tanstack/react-query'
import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { ApiError } from '../../shared/api/ApiError'
import { FormMessage } from '../../shared/ui/FormMessage'
import { adminApi, PAGE_SIZE } from './adminApi'
import { Pager } from './adminUi'
import styles from './AdminPage.module.css'

const KNOWN = [
  'LIMITS',
  'SUSPEND',
  'UNSUSPEND',
  'BAN',
  'UNBAN',
  'DELETE',
  'PASSWORD_RESET_MAIL',
  'VERIFY_MAIL',
  'INVITE_CREATE',
  'INVITE_REVOKE',
]

export function AuditTab() {
  const { t, i18n } = useTranslation()
  const [page, setPage] = useState(0)
  const audit = useQuery({ queryKey: ['admin', 'audit', page], queryFn: () => adminApi.audit(page) })
  const when = (iso: string) =>
    new Intl.DateTimeFormat(i18n.language === 'ar' ? 'ar-EG-u-nu-latn' : 'en', {
      dateStyle: 'medium',
      timeStyle: 'short',
    }).format(new Date(iso))

  return (
    <div className={styles.panel}>
      <p className={styles.muted}>{t('admin.audit.note')}</p>
      {audit.isPending ? <p aria-busy="true">{t('admin.loading')}</p> : null}
      {audit.isError ? (
        <FormMessage kind="error">
          {audit.error instanceof ApiError ? audit.error.message : t('error.generic')}
        </FormMessage>
      ) : null}
      {audit.data && audit.data.items.length === 0 ? <p>{t('admin.audit.none')}</p> : null}
      {audit.data?.items.map((line) => (
        <article key={line.id} className={styles.card}>
          <div className={`${styles.row} ${styles.spread}`}>
            <strong>
              {KNOWN.includes(line.action) ? t(`admin.audit.action.${line.action}`) : line.action}
            </strong>
            <span className={styles.muted}>{when(line.createdAt)}</span>
          </div>
          {line.targetEmail ? (
            <span dir="ltr" className={styles.email}>
              {line.targetEmail}
            </span>
          ) : null}
          {line.reason ? <p className={styles.muted}>{line.reason}</p> : null}
        </article>
      ))}
      {audit.data ? (
        <Pager page={audit.data.page} size={PAGE_SIZE} total={audit.data.total} onPage={setPage} />
      ) : null}
    </div>
  )
}
