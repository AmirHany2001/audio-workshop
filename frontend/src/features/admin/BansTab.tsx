import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useState, type FormEvent } from 'react'
import { useTranslation } from 'react-i18next'
import { ApiError } from '../../shared/api/ApiError'
import { formatDate } from '../../shared/format'
import { Button } from '../../shared/ui/Button'
import { FormMessage } from '../../shared/ui/FormMessage'
import { adminApi } from './adminApi'
import { Labelled } from './adminUi'
import styles from './AdminPage.module.css'

export function BansTab() {
  const { t } = useTranslation()
  const queryClient = useQueryClient()
  const bans = useQuery({ queryKey: ['admin', 'bans'], queryFn: adminApi.bans })
  const [email, setEmail] = useState('')
  const [reason, setReason] = useState('')

  const refresh = () => queryClient.invalidateQueries({ queryKey: ['admin'] })
  const add = useMutation({
    mutationFn: () => adminApi.ban(email, reason),
    onSuccess: async () => {
      setEmail('')
      setReason('')
      await refresh()
    },
  })
  const lift = useMutation({ mutationFn: (id: number) => adminApi.unban(id), onSuccess: refresh })

  function submit(event: FormEvent) {
    event.preventDefault()
    add.mutate()
  }
  const failure = (error: unknown) => (error instanceof ApiError ? error.message : t('error.generic'))

  return (
    <div className={styles.panel}>
      <form className={`${styles.card} ${styles.form}`} onSubmit={submit} aria-label={t('admin.bans.add')}>
        <h2>{t('admin.bans.add')}</h2>
        <p className={styles.muted}>{t('admin.bans.note')}</p>
        <div className={styles.inline}>
          <Labelled label={t('admin.bans.email')}>
            {(id) => (
              <input
                id={id}
                className={styles.input}
                type="email"
                dir="ltr"
                required
                value={email}
                onChange={(event) => setEmail(event.target.value)}
              />
            )}
          </Labelled>
          <Labelled label={t('admin.reason')}>
            {(id) => (
              <input
                id={id}
                className={styles.input}
                maxLength={500}
                value={reason}
                onChange={(event) => setReason(event.target.value)}
              />
            )}
          </Labelled>
        </div>
        <div className={styles.row}>
          <Button type="submit" variant="secondary" disabled={add.isPending}>
            {t('admin.bans.addButton')}
          </Button>
        </div>
        {add.isError ? <FormMessage kind="error">{failure(add.error)}</FormMessage> : null}
      </form>

      {bans.isPending ? <p aria-busy="true">{t('admin.loading')}</p> : null}
      {bans.isError ? <FormMessage kind="error">{failure(bans.error)}</FormMessage> : null}
      {bans.data && bans.data.length === 0 ? <p>{t('admin.bans.none')}</p> : null}
      {lift.isError ? <FormMessage kind="error">{failure(lift.error)}</FormMessage> : null}

      {bans.data?.map((ban) => (
        <article key={ban.id} className={styles.card} aria-label={ban.email}>
          <div className={`${styles.row} ${styles.spread}`}>
            <span className={styles.email} dir="ltr">
              {ban.email}
            </span>
            <Button variant="ghost" disabled={lift.isPending} onClick={() => lift.mutate(ban.id)}>
              {t('admin.bans.lift')}
            </Button>
          </div>
          <p className={styles.muted}>
            {t('admin.bans.since', { date: formatDate(ban.createdAt) })}
            {ban.reason ? ` · ${ban.reason}` : ''}
          </p>
        </article>
      ))}
    </div>
  )
}
