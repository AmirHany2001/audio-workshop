import type { ButtonHTMLAttributes } from 'react'
import { Link, type LinkProps } from 'react-router'
import styles from './Button.module.css'

type Variant = 'primary' | 'secondary' | 'ghost'

export function buttonClass(variant: Variant, className?: string) {
  return classes(variant, className)
}

function classes(variant: Variant, className?: string) {
  return `${styles.button} ${styles[variant]} ${className ?? ''}`
}

/** The primary variant is the scarlet one: use it once per screen. */
export function Button({
  variant = 'secondary',
  className,
  ...rest
}: ButtonHTMLAttributes<HTMLButtonElement> & { variant?: Variant }) {
  return <button type="button" className={classes(variant, className)} {...rest} />
}

export function LinkButton({ variant = 'secondary', className, ...rest }: LinkProps & { variant?: Variant }) {
  return <Link className={classes(variant, className)} {...rest} />
}
