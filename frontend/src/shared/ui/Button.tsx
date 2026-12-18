import { forwardRef, type ButtonHTMLAttributes } from 'react'
import { Link, type LinkProps } from 'react-router'
import styles from './Button.module.css'

type Variant = 'primary' | 'secondary' | 'ghost'

export function buttonClass(variant: Variant, className?: string, small = false) {
  return classes(variant, className, small)
}

function classes(variant: Variant, className?: string, small = false) {
  return `${styles.button} ${styles[variant]} ${small ? styles.small : ''} ${className ?? ''}`
}

/** The primary variant is the scarlet one: use it once per screen. */
export const Button = forwardRef<
  HTMLButtonElement,
  ButtonHTMLAttributes<HTMLButtonElement> & { variant?: Variant }
>(function Button({ variant = 'secondary', className, ...rest }, ref) {
  return <button ref={ref} type="button" className={classes(variant, className)} {...rest} />
})

export function LinkButton({
  variant = 'secondary',
  small = false,
  className,
  ...rest
}: LinkProps & { variant?: Variant; small?: boolean }) {
  return <Link className={classes(variant, className, small)} {...rest} />
}
