import { forwardRef, useId, useState, type InputHTMLAttributes, type ReactNode } from 'react'
import { useTranslation } from 'react-i18next'
import styles from './Fields.module.css'

type Props = InputHTMLAttributes<HTMLInputElement> & {
  label: string
  error?: string
  hint?: ReactNode
  /** E-mail addresses and passwords are always left to right, even on the Arabic page. */
  ltr?: boolean
}

function EyeIcon({ off }: { off: boolean }) {
  return (
    <svg
      width="20"
      height="20"
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      strokeWidth="1.7"
      strokeLinecap="round"
      strokeLinejoin="round"
      aria-hidden="true"
    >
      <path d="M2 12s3.6-7 10-7 10 7 10 7-3.6 7-10 7S2 12 2 12Z" />
      <circle cx="12" cy="12" r="3" />
      {off ? <path d="M4 4l16 16" /> : null}
    </svg>
  )
}

export const TextField = forwardRef<HTMLInputElement, Props>(function TextField(
  { label, error, hint, ltr, ...input },
  ref,
) {
  const id = useId()
  const { t } = useTranslation()
  const [shown, setShown] = useState(false)
  const isPassword = input.type === 'password'
  const describedBy = [error ? `${id}-error` : null, hint ? `${id}-hint` : null].filter(Boolean).join(' ')
  return (
    <div className={styles.field}>
      <label htmlFor={id}>{label}</label>
      <div className={styles.inputWrap}>
        <input
          {...input}
          type={isPassword && shown ? 'text' : input.type}
          ref={ref}
          id={id}
          dir={ltr ? 'ltr' : undefined}
          className={`${styles.input} ${error ? styles.invalid : ''} ${isPassword ? styles.withToggle : ''}`}
          aria-invalid={error ? true : undefined}
          aria-describedby={describedBy || undefined}
        />
        {isPassword ? (
          <button
            type="button"
            className={styles.toggle}
            onClick={() => setShown((v) => !v)}
            aria-pressed={shown}
            aria-label={t(shown ? 'password.hide' : 'password.show')}
          >
            <EyeIcon off={shown} />
          </button>
        ) : null}
      </div>
      {hint ? (
        <p id={`${id}-hint`} className={styles.hint}>
          {hint}
        </p>
      ) : null}
      {error ? (
        <p id={`${id}-error`} className={styles.error} role="alert">
          <span aria-hidden="true">⚠ </span>
          {error}
        </p>
      ) : null}
    </div>
  )
})
