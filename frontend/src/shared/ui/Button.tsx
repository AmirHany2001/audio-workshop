import { forwardRef, type ButtonHTMLAttributes } from 'react'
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
export const Button = forwardRef<
  HTMLButtonElement,
  ButtonHTMLAttributes<HTMLButtonElement> & { variant?: Variant }
>(function Button({ variant = 'secondary', className, ...rest }, ref) {
  return <button ref={ref} type="button" className={classes(variant, className)} {...rest} />
})

export function LinkButton({ variant = 'secondary', className, ...rest }: LinkProps & { variant?: Variant }) {
  return <Link className={classes(variant, className)} {...rest} />
}
