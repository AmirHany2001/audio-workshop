import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useState, type FormEvent } from 'react'
import { useTranslation } from 'react-i18next'
import { ApiError } from '../../shared/api/ApiError'
import { formatBytes, formatDate } from '../../shared/format'
import { Button } from '../../shared/ui/Button'
import { FormMessage } from '../../shared/ui/FormMessage'
import { adminApi, PAGE_SIZE, type AdminUser } from './adminApi'
import { Pager } from './adminUi'
import { BanDialog, DeleteUserDialog, LimitsDialog, SuspendDialog } from './UserDialogs'
import styles from './AdminPage.module.css'

type Dialog = { kind: 'suspend' | 'ban' | 'delete' | 'limits'; user: AdminUser }

export function UsersTab() {
  const { t } = useTranslation()
  const queryClient = useQueryClient()
  const [typed, setTyped] = useState('')
  const [search, setSearch] = useState('')
  const [page, setPage] = useState(0)
  const [dialog, setDialog] = useState<Dialog | null>(null)
  const [busy, setBusy] = useState(false)
  const [problem, setProblem] = useState<string | null>(null)
  const [notice, setNotice] = useState<string | null>(null)

  const users = useQuery({
    queryKey: ['admin', 'users', search, page],
    queryFn: () => adminApi.users(search, page),
  })

  function submitSearch(event: FormEvent) {
    event.preventDefault()
    setPage(0)
    setSearch(typed.trim())
  }

  /** Runs one action, then refreshes the list. The server's message is shown when it refuses. */
  async function run(action: () => Promise<unknown>, done: string, closeDialog: boolean) {
    setBusy(true)
    setProblem(null)
    setNotice(null)
    try {
      await action()
      setNotice(done)
      if (closeDialog) setDialog(null)
      await queryClient.invalidateQueries({ queryKey: ['admin'] })
    } catch (error) {
      setProblem(error instanceof ApiError ? error.message : t('error.generic'))
    } finally {
      setBusy(false)
    }
  }

  function open(kind: Dialog['kind'], user: AdminUser) {
    setProblem(null)
    setNotice(null)
    setDialog({ kind, user })
  }

  return (
    <div className={styles.panel}>
      <form className={styles.inline} onSubmit={submitSearch} role="search">
        <label className={styles.label}>
          {t('admin.users.search')}
          <input
            className={styles.input}
            dir="ltr"
            value={typed}
            onChange={(event) => setTyped(event.target.value)}
          />
        </label>
        <Button type="submit" variant="secondary">
          {t('admin.users.searchButton')}
        </Button>
      </form>

      {notice ? <FormMessage kind="info">{notice}</FormMessage> : null}
      {problem && !dialog ? <FormMessage kind="error">{problem}</FormMessage> : null}
      {users.isPending ? <p aria-busy="true">{t('admin.loading')}</p> : null}
      {users.isError ? (
        <FormMessage kind="error">
          {users.error instanceof ApiError ? users.error.message : t('error.generic')}
        </FormMessage>
      ) : null}
      {users.data && users.data.items.length === 0 ? <p>{t('admin.users.none')}</p> : null}

      {users.data?.items.map((user) => (
        <article key={user.id} className={styles.card} aria-label={user.email}>
          <div className={`${styles.row} ${styles.spread}`}>
            <span className={styles.email} dir="ltr">
              {user.email}
            </span>
            <div className={styles.badges}>
              {user.role === 'ADMIN' ? <span className={styles.badge}>{t('admin.users.admin')}</span> : null}
              <span className={styles.badge}>
                {t(user.hasPassword ? 'admin.users.password' : 'admin.users.googleOnly')}
              </span>
              {!user.emailVerified ? (
                <span className={`${styles.badge} ${styles.warn}`}>{t('admin.users.unverified')}</span>
              ) : null}
              {user.status === 'SUSPENDED' && user.suspendedUntil ? (
                <span className={`${styles.badge} ${styles.warn}`}>
                  {t('admin.users.suspendedUntil', { date: formatDate(user.suspendedUntil) })}
                </span>
              ) : null}
              {user.status === 'BANNED' ? (
                <span className={`${styles.badge} ${styles.bad}`}>{t('admin.users.banned')}</span>
              ) : null}
            </div>
          </div>
          <dl className={styles.facts}>
            <div>{t('admin.users.joined', { date: formatDate(user.createdAt) })}</div>
            <div>
              {user.lastActiveAt
                ? t('admin.users.lastActive', { date: formatDate(user.lastActiveAt) })
                : t('admin.users.neverActive')}
            </div>
            <div>{t('admin.users.clips', { n: user.clipCount })}</div>
            <div>{formatBytes(user.usedBytes)}</div>
          </dl>
          {(user.maxClipsOverride ??
            user.maxStorageMbOverride ??
            user.dailySplitsOverride ??
            user.dailyCharsOverride ??
            user.dailyMelodiesOverride ??
            null) !== null ? (
            <p className={styles.muted}>{t('admin.users.ownLimits')}</p>
          ) : null}
          {user.role === 'ADMIN' ? (
            <div className={styles.actions}>
              <Button variant="ghost" disabled={busy} onClick={() => open('limits', user)}>
                {t('admin.users.limits')}
              </Button>
            </div>
          ) : null}
          {user.role === 'USER' ? (
            <div className={styles.actions}>
              <Button variant="ghost" disabled={busy} onClick={() => open('limits', user)}>
                {t('admin.users.limits')}
              </Button>
              <Button
                variant="ghost"
                disabled={busy}
                onClick={() =>
                  void run(() => adminApi.sendPasswordLink(user.id), t('admin.users.linkSent'), false)
                }
              >
                {t('admin.users.sendLink')}
              </Button>
              {!user.emailVerified ? (
                <Button
                  variant="ghost"
                  disabled={busy}
                  onClick={() =>
                    void run(
                      () => adminApi.sendConfirmation(user.id),
                      t('admin.users.confirmationSent'),
                      false,
                    )
                  }
                >
                  {t('admin.users.sendConfirmation')}
                </Button>
              ) : null}
              {user.status === 'SUSPENDED' ? (
                <Button
                  variant="ghost"
                  disabled={busy}
                  onClick={() => void run(() => adminApi.unsuspend(user.id), t('admin.users.lifted'), false)}
                >
                  {t('admin.users.lift')}
                </Button>
              ) : null}
              {user.status !== 'BANNED' ? (
                <>
                  <Button variant="ghost" disabled={busy} onClick={() => open('suspend', user)}>
                    {t('admin.users.suspend')}
                  </Button>
                  <Button variant="ghost" disabled={busy} onClick={() => open('ban', user)}>
                    {t('admin.users.ban')}
                  </Button>
                </>
              ) : (
                <span className={styles.muted}>{t('admin.users.bannedNote')}</span>
              )}
              <Button variant="ghost" disabled={busy} onClick={() => open('delete', user)}>
                {t('admin.users.delete')}
              </Button>
            </div>
          ) : null}
        </article>
      ))}

      {users.data ? (
        <Pager page={users.data.page} size={PAGE_SIZE} total={users.data.total} onPage={setPage} />
      ) : null}

      {dialog?.kind === 'limits' && users.data ? (
        <LimitsDialog
          user={dialog.user}
          defaults={users.data.defaults}
          busy={busy}
          problem={problem}
          onCancel={() => setDialog(null)}
          onConfirm={(limits) =>
            void run(() => adminApi.setLimits(dialog.user.id, limits), t('admin.users.limitsSaved'), true)
          }
        />
      ) : null}
      {dialog?.kind === 'suspend' ? (
        <SuspendDialog
          user={dialog.user}
          busy={busy}
          problem={problem}
          onCancel={() => setDialog(null)}
          onConfirm={(days, reason) =>
            void run(() => adminApi.suspend(dialog.user.id, days, reason), t('admin.users.suspended'), true)
          }
        />
      ) : null}
      {dialog?.kind === 'ban' ? (
        <BanDialog
          user={dialog.user}
          busy={busy}
          problem={problem}
          onCancel={() => setDialog(null)}
          onConfirm={(reason) =>
            void run(() => adminApi.ban(dialog.user.email, reason), t('admin.users.bannedDone'), true)
          }
        />
      ) : null}
      {dialog?.kind === 'delete' ? (
        <DeleteUserDialog
          user={dialog.user}
          busy={busy}
          problem={problem}
          onCancel={() => setDialog(null)}
          onConfirm={(email, reason) =>
            void run(() => adminApi.deleteUser(dialog.user.id, email, reason), t('admin.users.deleted'), true)
          }
        />
      ) : null}
    </div>
  )
}
