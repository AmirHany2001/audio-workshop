import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Button } from '../../shared/ui/Button'
import { AuditTab } from './AuditTab'
import { BansTab } from './BansTab'
import { InvitesTab } from './InvitesTab'
import { UsersTab } from './UsersTab'
import styles from './AdminPage.module.css'

const TABS = ['users', 'invites', 'bans', 'audit'] as const
type Tab = (typeof TABS)[number]

/** The administrator's page. Who may open it is decided by the route guard and, for real, by the server. */
export function AdminPage() {
  const { t } = useTranslation()
  const [tab, setTab] = useState<Tab>('users')
  return (
    <main className={styles.page}>
      <h1>{t('admin.title')}</h1>
      <div className={styles.tabs} role="tablist" aria-label={t('admin.title')}>
        {TABS.map((name) => (
          <Button
            key={name}
            role="tab"
            aria-selected={tab === name}
            variant={tab === name ? 'primary' : 'ghost'}
            onClick={() => setTab(name)}
          >
            {t(`admin.tab.${name}`)}
          </Button>
        ))}
      </div>
      <div role="tabpanel">
        {tab === 'users' ? <UsersTab /> : null}
        {tab === 'invites' ? <InvitesTab /> : null}
        {tab === 'bans' ? <BansTab /> : null}
        {tab === 'audit' ? <AuditTab /> : null}
      </div>
    </main>
  )
}
