import { useId, type ReactNode } from 'react'
import { useTranslation } from 'react-i18next'
import { Button } from '../../shared/ui/Button'
import styles from './AdminPage.module.css'

/** A labelled plain input/select wrapper used by the admin forms. */
export function Labelled({ label, children }: { label: string; children: (id: string) => ReactNode }) {
  const id = useId()
  return (
    <div className={styles.label}>
      <label htmlFor={id}>{label}</label>
      {children(id)}
    </div>
  )
}

/** Previous / next for a paged list. Pages count from 0 on the server and from 1 on the screen. */
export function Pager({
  page,
  size,
  total,
  onPage,
}: {
  page: number
  size: number
  total: number
  onPage: (page: number) => void
}) {
  const { t } = useTranslation()
  const pages = Math.max(1, Math.ceil(total / size))
  if (pages <= 1) return null
  return (
    <nav className={styles.pager} aria-label={t('admin.pages')}>
      <Button variant="ghost" disabled={page <= 0} onClick={() => onPage(page - 1)}>
        {t('admin.previous')}
      </Button>
      <span>{t('admin.pageOf', { page: page + 1, pages })}</span>
      <Button variant="ghost" disabled={page + 1 >= pages} onClick={() => onPage(page + 1)}>
        {t('admin.next')}
      </Button>
    </nav>
  )
}
