import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { ConfirmDialog } from '../../shared/ui/ConfirmDialog'
import { FormMessage } from '../../shared/ui/FormMessage'
import type { AdminUser, LimitDefaults, Limits } from './adminApi'
import { Labelled } from './adminUi'
import styles from './AdminPage.module.css'

const DAYS = [1, 3, 7, 30, 90, 365]

type Props = {
  user: AdminUser
  busy: boolean
  problem: string | null
  onCancel: () => void
}

export function SuspendDialog({
  user,
  busy,
  problem,
  onCancel,
  onConfirm,
}: Props & { onConfirm: (days: number, reason: string) => void }) {
  const { t } = useTranslation()
  const [days, setDays] = useState(30)
  const [reason, setReason] = useState('')
  return (
    <ConfirmDialog
      title={t('admin.suspend.title')}
      confirmLabel={t('admin.suspend.confirm')}
      cancelLabel={t('clip.cancel')}
      busy={busy}
      onCancel={onCancel}
      onConfirm={() => onConfirm(days, reason)}
    >
      <div className={styles.dialogBody}>
        <p dir="ltr">{user.email}</p>
        <p>{t('admin.suspend.text')}</p>
        <Labelled label={t('admin.suspend.days')}>
          {(id) => (
            <select
              id={id}
              className={styles.select}
              value={days}
              onChange={(event) => setDays(Number(event.target.value))}
            >
              {DAYS.map((d) => (
                <option key={d} value={d}>
                  {t('admin.suspend.option', { n: d })}
                </option>
              ))}
            </select>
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
        {problem ? <FormMessage kind="error">{problem}</FormMessage> : null}
      </div>
    </ConfirmDialog>
  )
}

export function BanDialog({
  user,
  busy,
  problem,
  onCancel,
  onConfirm,
}: Props & { onConfirm: (reason: string) => void }) {
  const { t } = useTranslation()
  const [reason, setReason] = useState('')
  return (
    <ConfirmDialog
      title={t('admin.ban.title')}
      confirmLabel={t('admin.ban.confirm')}
      cancelLabel={t('clip.cancel')}
      busy={busy}
      onCancel={onCancel}
      onConfirm={() => onConfirm(reason)}
    >
      <div className={styles.dialogBody}>
        <p dir="ltr">{user.email}</p>
        <p>{t('admin.ban.text')}</p>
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
        {problem ? <FormMessage kind="error">{problem}</FormMessage> : null}
      </div>
    </ConfirmDialog>
  )
}

/** Deleting needs the address typed again, so a click on the wrong row cannot remove someone. */
export function DeleteUserDialog({
  user,
  busy,
  problem,
  onCancel,
  onConfirm,
}: Props & { onConfirm: (email: string, reason: string) => void }) {
  const { t } = useTranslation()
  const [typed, setTyped] = useState('')
  const [reason, setReason] = useState('')
  const matches = typed.trim().toLowerCase() === user.email.toLowerCase()
  return (
    <ConfirmDialog
      title={t('admin.delete.title')}
      confirmLabel={t('admin.delete.confirm')}
      cancelLabel={t('clip.cancel')}
      busy={busy || !matches}
      onCancel={onCancel}
      onConfirm={() => onConfirm(typed, reason)}
    >
      <div className={styles.dialogBody}>
        <p>{t('admin.delete.text', { n: user.clipCount })}</p>
        <p dir="ltr">
          <code>{user.email}</code>
        </p>
        <Labelled label={t('admin.delete.type')}>
          {(id) => (
            <input
              id={id}
              dir="ltr"
              className={styles.input}
              autoComplete="off"
              value={typed}
              onChange={(event) => setTyped(event.target.value)}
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
        {problem ? <FormMessage kind="error">{problem}</FormMessage> : null}
      </div>
    </ConfirmDialog>
  )
}

const LIMIT_FIELDS = [
  { key: 'maxClips', min: 1, max: 1000 },
  { key: 'maxStorageMb', min: 30, max: 5120 },
  { key: 'dailySplits', min: 0, max: 100 },
  { key: 'dailyChars', min: 0, max: 100000 },
  { key: 'dailyMelodies', min: 0, max: 100 },
] as const

/** An account's own limits. An empty box means "the default", shown inside it. */
export function LimitsDialog({
  user,
  defaults,
  busy,
  problem,
  onCancel,
  onConfirm,
}: Props & { defaults: LimitDefaults; onConfirm: (limits: Limits) => void }) {
  const { t } = useTranslation()
  const [typed, setTyped] = useState({
    maxClips: user.maxClipsOverride?.toString() ?? '',
    maxStorageMb: user.maxStorageMbOverride?.toString() ?? '',
    dailySplits: user.dailySplitsOverride?.toString() ?? '',
    dailyChars: user.dailyCharsOverride?.toString() ?? '',
    dailyMelodies: user.dailyMelodiesOverride?.toString() ?? '',
  })
  const numberOf = (text: string) => (text.trim() === '' ? null : Number(text))
  const invalid = LIMIT_FIELDS.some(({ key, min, max }) => {
    const value = numberOf(typed[key])
    return value !== null && !(Number.isInteger(value) && value >= min && value <= max)
  })
  return (
    <ConfirmDialog
      title={t('admin.limits.title')}
      confirmLabel={t('admin.limits.confirm')}
      cancelLabel={t('clip.cancel')}
      busy={busy || invalid}
      onCancel={onCancel}
      onConfirm={() =>
        onConfirm({
          maxClips: numberOf(typed.maxClips),
          maxStorageMb: numberOf(typed.maxStorageMb),
          dailySplits: numberOf(typed.dailySplits),
          dailyChars: numberOf(typed.dailyChars),
          dailyMelodies: numberOf(typed.dailyMelodies),
        })
      }
    >
      <div className={styles.dialogBody}>
        <p dir="ltr">{user.email}</p>
        <p>{t('admin.limits.text')}</p>
        {LIMIT_FIELDS.map(({ key, min, max }) => (
          <Labelled key={key} label={t(`admin.limits.${key}`, { min, max })}>
            {(id) => (
              <input
                id={id}
                dir="ltr"
                inputMode="numeric"
                className={styles.input}
                placeholder={String(defaults[key])}
                value={typed[key]}
                onChange={(event) => setTyped({ ...typed, [key]: event.target.value })}
              />
            )}
          </Labelled>
        ))}
        {problem ? <FormMessage kind="error">{problem}</FormMessage> : null}
      </div>
    </ConfirmDialog>
  )
}
