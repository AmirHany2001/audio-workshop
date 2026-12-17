import { forwardRef, useId, type InputHTMLAttributes, type ReactNode } from 'react'
import styles from './Fields.module.css'

type Props = Omit<InputHTMLAttributes<HTMLInputElement>, 'type'> & { label: ReactNode; error?: string }

export const CheckboxField = forwardRef<HTMLInputElement, Props>(function CheckboxField(
  { label, error, ...input },
  ref,
) {
  const id = useId()
  return (
    <div className={styles.field}>
      <label className={styles.check} htmlFor={id}>
        <input {...input} ref={ref} id={id} type="checkbox" aria-invalid={error ? true : undefined} />
        <span>{label}</span>
      </label>
      {error ? (
        <p className={styles.error} role="alert">
          <span aria-hidden="true">⚠ </span>
          {error}
        </p>
      ) : null}
    </div>
  )
})
