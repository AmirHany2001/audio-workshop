import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useState, type FormEvent } from 'react'
import { useTranslation } from 'react-i18next'
import { ApiError } from '../../shared/api/ApiError'
import { formatDate } from '../../shared/format'
import { Button } from '../../shared/ui/Button'
import { ConfirmDialog } from '../../shared/ui/ConfirmDialog'
import { FormMessage } from '../../shared/ui/FormMessage'
import { adminApi, type CreatedInvite, type Invite } from './adminApi'
import { Labelled } from './adminUi'
import styles from './AdminPage.module.css'

export function InvitesTab() {
  const { t } = useTranslation()
  const queryClient = useQueryClient()
  const invites = useQuery({ queryKey: ['admin', 'invites'], queryFn: adminApi.invites })
  const [maxUses, setMaxUses] = useState('1')
  const [days, setDays] = useState('')
  const [note, setNote] = useState('')
  const [created, setCreated] = useState<CreatedInvite | null>(null)
  const [revoking, setRevoking] = useState<Invite | null>(null)
  const [copied, setCopied] = useState(false)

  const create = useMutation({
    mutationFn: () => adminApi.createInvite(Number(maxUses), days === '' ? undefined : Number(days), note),
    onSuccess: async (made) => {
      setCreated(made)
      setCopied(false)
      setNote('')
      await queryClient.invalidateQueries({ queryKey: ['admin'] })
    },
  })
  const revoke = useMutation({
    mutationFn: (id: number) => adminApi.revokeInvite(id),
    onSuccess: async () => {
      setRevoking(null)
      await queryClient.invalidateQueries({ queryKey: ['admin'] })
    },
  })

  function submit(event: FormEvent) {
    event.preventDefault()
    create.mutate()
  }

  async function copy(code: string) {
    await navigator.clipboard?.writeText(code)
    setCopied(true)
  }

  const failure = (error: unknown) => (error instanceof ApiError ? error.message : t('error.generic'))

  return (
    <div className={styles.panel}>
      <form className={`${styles.card} ${styles.form}`} onSubmit={submit} aria-label={t('admin.invites.new')}>
        <h2>{t('admin.invites.new')}</h2>
        <div className={styles.inline}>
          <Labelled label={t('admin.invites.maxUses')}>
            {(id) => (
              <input
                id={id}
                className={styles.input}
                type="number"
                min={1}
                max={100}
                value={maxUses}
                onChange={(event) => setMaxUses(event.target.value)}
              />
            )}
          </Labelled>
          <Labelled label={t('admin.invites.days')}>
            {(id) => (
              <input
                id={id}
                className={styles.input}
                type="number"
                min={1}
                max={365}
                value={days}
                onChange={(event) => setDays(event.target.value)}
              />
            )}
          </Labelled>
          <Labelled label={t('admin.invites.note')}>
            {(id) => (
              <input
                id={id}
                className={styles.input}
                maxLength={100}
                value={note}
                onChange={(event) => setNote(event.target.value)}
              />
            )}
          </Labelled>
        </div>
        <div className={styles.row}>
          <Button type="submit" variant="primary" disabled={create.isPending}>
            {t('admin.invites.create')}
          </Button>
        </div>
        {create.isError ? <FormMessage kind="error">{failure(create.error)}</FormMessage> : null}
      </form>

      {created ? (
        <section className={styles.card} aria-label={t('admin.invites.created')}>
          <h2>{t('admin.invites.created')}</h2>
          <p className={styles.muted}>{t('admin.invites.shownOnce')}</p>
          <div className={styles.row}>
            <span className={styles.code} dir="ltr">
              {created.code}
            </span>
            <Button variant="secondary" onClick={() => void copy(created.code)}>
              {copied ? t('account.delete.copied') : t('account.delete.copy')}
            </Button>
          </div>
        </section>
      ) : null}

      {invites.isPending ? <p aria-busy="true">{t('admin.loading')}</p> : null}
      {invites.isError ? <FormMessage kind="error">{failure(invites.error)}</FormMessage> : null}
      {invites.data && invites.data.length === 0 ? <p>{t('admin.invites.none')}</p> : null}

      {invites.data?.map((invite) => (
        <article key={invite.id} className={styles.card} aria-label={invite.note ?? `#${invite.id}`}>
          <div className={`${styles.row} ${styles.spread}`}>
            <span className={styles.email}>{invite.note ?? t('admin.invites.noNote')}</span>
            <span className={`${styles.badge} ${invite.state === 'ACTIVE' ? styles.warn : ''}`}>
              {t(`admin.invites.state.${invite.state}`)}
            </span>
          </div>
          <dl className={styles.facts}>
            <div>{t('admin.invites.uses', { used: invite.usedCount, max: invite.maxUses })}</div>
            <div>{t('admin.invites.createdOn', { date: formatDate(invite.createdAt) })}</div>
            {invite.expiresAt ? (
              <div>{t('admin.invites.expires', { date: formatDate(invite.expiresAt) })}</div>
            ) : null}
          </dl>
          {invite.usedBy.length > 0 ? (
            <p className={styles.muted} dir="ltr">
              {t('admin.invites.usedBy')} {invite.usedBy.join(', ')}
            </p>
          ) : null}
          {invite.state === 'ACTIVE' ? (
            <div className={styles.actions}>
              <Button variant="ghost" onClick={() => setRevoking(invite)}>
                {t('admin.invites.revoke')}
              </Button>
            </div>
          ) : null}
        </article>
      ))}

      {revoking ? (
        <ConfirmDialog
          title={t('admin.invites.revokeTitle')}
          confirmLabel={t('admin.invites.revoke')}
          cancelLabel={t('clip.cancel')}
          busy={revoke.isPending}
          onCancel={() => setRevoking(null)}
          onConfirm={() => revoke.mutate(revoking.id)}
        >
          <div className={styles.dialogBody}>
            <p>{t('admin.invites.revokeText')}</p>
            {revoke.isError ? <FormMessage kind="error">{failure(revoke.error)}</FormMessage> : null}
          </div>
        </ConfirmDialog>
      ) : null}
    </div>
  )
}
