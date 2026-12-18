import { useTranslation } from 'react-i18next'
import { PASSWORD_MAX_BYTES, PASSWORD_MIN, PASSWORD_RULES } from './schemas'
import styles from './PasswordRules.module.css'

/** The rules for a new password, each ticked as soon as it is met. A tick is a symbol AND words, never colour alone. */
export function PasswordRules({ value }: { value: string }) {
  const { t } = useTranslation()
  return (
    <div className={styles.box}>
      <p className={styles.title}>{t('rules.title')}</p>
      <ul className={styles.list}>
        {PASSWORD_RULES.map((rule) => {
          const met = rule.test(value)
          return (
            <li key={rule.id} className={met ? styles.met : styles.pending}>
              <span aria-hidden="true">{met ? '✓' : '○'}</span>
              <span>{t(`rules.${rule.id}`, { min: PASSWORD_MIN, max: PASSWORD_MAX_BYTES })}</span>
              <span className={styles.sr}>{met ? t('rules.met') : t('rules.notYet')}</span>
            </li>
          )
        })}
      </ul>
    </div>
  )
}
