import { useTranslation } from 'react-i18next'
import { buttonClass } from '../../shared/ui/Button'
import { GOOGLE_START_URL } from './authApi'

/** A plain link, not a fetch: Google needs the whole page to move there (a full navigation). */
export function GoogleButton() {
  const { t } = useTranslation()
  return (
    <a className={buttonClass('secondary')} href={GOOGLE_START_URL}>
      {t('auth.google')}
    </a>
  )
}
